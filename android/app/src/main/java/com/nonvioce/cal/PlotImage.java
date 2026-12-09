package com.nonvioce.cal;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;

/**
 * 把绘图数据渲染成 PNG，供 MCP 以图片内容块返回给 AI 客户端。
 *
 * 为什么自己画：Symja 自带的渲染器走 Java2D/AWT，Android 上根本没有
 * （Config.JAVA_AWT_DESKTOP_AVAILABLE 在 Android 上是 false）。
 * 但 MCP 服务器就跑在 App 进程里，可以直接用 android.graphics，
 * 所以自己画一条折线图不难，还能顺手把坐标轴画上。
 *
 * 输入是 {@link SymjaBridge#plotSync} 产生的 JSON：
 * {"type":"plot","elements":[{"type":"line"|"point","color":"#RRGGBB","points":[[x,y],...]}],...}
 */
public final class PlotImage {

    private static final String TAG = "PlotImage";

    private static final int PAD_LEFT = 52;
    private static final int PAD_RIGHT = 14;
    private static final int PAD_TOP = 14;
    private static final int PAD_BOTTOM = 30;

    /** 单边像素上限。超过就放弃渲染（只回坐标），别让 Bitmap 分配把进程撑爆。 */
    private static final int MAX_SIDE = 4096;
    /** 总像素上限：4096x4096 的 ARGB_8888 要 64MB，16M 像素约 64MB 已是极限。 */
    private static final long MAX_PIXELS = 16L * 1024 * 1024;
    /** 单轴刻度数量上限。正常情况下 niceStep 只产生 6~10 条。 */
    private static final int MAX_TICKS = 64;

    private PlotImage() {
    }

    /** 渲染成 base64 编码的 PNG。任何失败都返回 null（MCP 那边就只回坐标）。 */
    public static String renderPngBase64(String plotJson, int width, int height) {
        try {
            // 尺寸校验：0 / 负数会让 createBitmap 抛 IllegalArgumentException，
            // 超大值直接 OOM（OutOfMemoryError 是 Error，外面的 catch 兜不住）。
            // 目前唯一的调用方写死 640x400，这里是防御性的，但接口是 public 的。
            if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE
                    || (long) width * height > MAX_PIXELS) {
                Log.w(TAG, "位图尺寸超出允许范围: " + width + "x" + height);
                return null;
            }

            JSONObject root = new JSONObject(plotJson);
            JSONArray elements = root.optJSONArray("elements");
            if (elements == null || elements.length() == 0) return null;

            // ── 定界 ──────────────────────────────────────────────
            double x0 = Double.POSITIVE_INFINITY, x1 = Double.NEGATIVE_INFINITY;
            double y0 = Double.POSITIVE_INFINITY, y1 = Double.NEGATIVE_INFINITY;
            for (int e = 0; e < elements.length(); e++) {
                JSONArray pts = elements.getJSONObject(e).optJSONArray("points");
                if (pts == null) continue;
                for (int i = 0; i < pts.length(); i++) {
                    JSONArray p = pts.getJSONArray(i);
                    double x = p.getDouble(0);
                    double y = p.getDouble(1);
                    if (Double.isNaN(x) || Double.isNaN(y)) continue;
                    if (Double.isInfinite(x) || Double.isInfinite(y)) continue;
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    y0 = Math.min(y0, y);
                    y1 = Math.max(y1, y);
                }
            }
            if (!isFinite(x0) || !isFinite(y0)) return null;   // 一个有限点都没有

            if (x1 - x0 < 1e-12) { x0 -= 1; x1 += 1; }
            if (y1 - y0 < 1e-12) { y0 -= 1; y1 += 1; }
            // 上下各留 5% 余量，别让曲线顶到边
            double yPad = (y1 - y0) * 0.05;
            y0 -= yPad;
            y1 += yPad;

            Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(Color.WHITE);

            final double fx0 = x0, fx1 = x1, fy0 = y0, fy1 = y1;
            float plotL = PAD_LEFT, plotR = width - PAD_RIGHT;
            float plotT = PAD_TOP, plotB = height - PAD_BOTTOM;

            // 数据坐标 -> 画布坐标
            class Map {
                float x(double v) { return (float) (plotL + (v - fx0) / (fx1 - fx0) * (plotR - plotL)); }
                float y(double v) { return (float) (plotB - (v - fy0) / (fy1 - fy0) * (plotB - plotT)); }
            }
            Map m = new Map();

            Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
            grid.setColor(0xFFE8E8EE);
            grid.setStrokeWidth(1f);

            Paint axis = new Paint(Paint.ANTI_ALIAS_FLAG);
            axis.setColor(0xFF9E9E9E);
            axis.setStrokeWidth(1.5f);

            Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
            text.setColor(0xFF757575);
            text.setTextSize(11f);

            // ── 网格与刻度 ────────────────────────────────────────
            double stepX = niceStep(fx1 - fx0);
            for (double v : ticks(fx0, fx1, stepX)) {
                float px = m.x(v);
                canvas.drawLine(px, plotT, px, plotB, grid);
                canvas.drawText(fmt(v), px - 10, plotB + 14, text);
            }
            double stepY = niceStep(fy1 - fy0);
            for (double v : ticks(fy0, fy1, stepY)) {
                float py = m.y(v);
                canvas.drawLine(plotL, py, plotR, py, grid);
                canvas.drawText(fmt(v), 4, py + 4, text);
            }

            // ── 坐标轴 ────────────────────────────────────────────
            if (fy0 <= 0 && fy1 >= 0) canvas.drawLine(plotL, m.y(0), plotR, m.y(0), axis);
            if (fx0 <= 0 && fx1 >= 0) canvas.drawLine(m.x(0), plotT, m.x(0), plotB, axis);

            // ── 曲线（超出边界就裁掉，别画到坐标轴外面）──────────────
            canvas.save();
            canvas.clipRect(plotL, plotT, plotR, plotB);
            for (int e = 0; e < elements.length(); e++) {
                JSONObject el = elements.getJSONObject(e);
                JSONArray pts = el.optJSONArray("points");
                if (pts == null || pts.length() == 0) continue;

                boolean isPoint = "point".equals(el.optString("type", "line"));
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(parseColor(el.optString("color", "#3F51B5")));

                if (isPoint) {
                    paint.setStyle(Paint.Style.FILL);
                    for (int i = 0; i < pts.length(); i++) {
                        JSONArray p = pts.getJSONArray(i);
                        double x = p.getDouble(0), y = p.getDouble(1);
                        if (!finite(x) || !finite(y)) continue;
                        canvas.drawCircle(m.x(x), m.y(y), 4f, paint);
                    }
                } else {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2.5f);
                    paint.setStrokeJoin(Paint.Join.ROUND);
                    Path path = new Path();
                    boolean pen = false;
                    for (int i = 0; i < pts.length(); i++) {
                        JSONArray p = pts.getJSONArray(i);
                        double x = p.getDouble(0), y = p.getDouble(1);
                        if (!finite(x) || !finite(y)) {
                            pen = false;   // 断点（极点）抬笔
                            continue;
                        }
                        float px = m.x(x), py = m.y(y);
                        if (!pen) {
                            path.moveTo(px, py);
                            pen = true;
                        } else {
                            path.lineTo(px, py);
                        }
                    }
                    canvas.drawPath(path, paint);
                }
            }
            canvas.restore();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            bmp.recycle();
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);

        } catch (JSONException | RuntimeException ex) {
            Log.w(TAG, "绘图 PNG 渲染失败，只回坐标", ex);
            return null;
        }
    }

    private static boolean finite(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    private static boolean isFinite(double v) {
        return finite(v);
    }

    private static int parseColor(String s) {
        try {
            return Color.parseColor(s);
        } catch (RuntimeException e) {
            return 0xFF3F51B5;
        }
    }

    /** 取 1/2/5 这种"好看"的刻度间隔。 */
    private static double niceStep(double span) {
        if (!finite(span) || span <= 0) return 1;
        double raw = span / 6.0;
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        // 跨度极小（subnormal）时 mag 会下溢成 0，步长跟着变 0 —— 兜成 1，
        // 否则调用方除以 0 得到 Infinity / NaN。
        for (double mm : new double[]{1, 2, 5, 10}) {
            if (raw <= mm * mag) {
                double step = mm * mag;
                return (finite(step) && step > 0) ? step : 1;
            }
        }
        double step = 10 * mag;
        return (finite(step) && step > 0) ? step : 1;
    }

    /**
     * [lo, hi] 上的刻度值。
     *
     * 为什么不用 `for (v = ...; v <= hi; v += step)`：double 的 `v += step` 在
     * |v| 远大于 step 时**不前进**（加上去被舍掉），循环就永远转下去 —— 渲染线程
     * 直接卡死。改成按下标 `first + i * step` 推进，并且封顶 MAX_TICKS 条，
     * 两种失控（不前进 / 条数爆炸）都堵住。
     *
     * 跨度或步长非有限、为 0、为负时直接放弃（返回空数组）：niceStep 在
     * subnormal 跨度下会下溢返回 0，除以 0 得到 NaN/Infinity，没法画。
     */
    private static double[] ticks(double lo, double hi, double step) {
        if (!finite(lo) || !finite(hi) || !finite(step) || step <= 0) return new double[0];
        double span = hi - lo;
        if (!finite(span) || span <= 0) return new double[0];

        double first = Math.ceil(lo / step) * step;
        if (!finite(first)) return new double[0];

        double[] out = new double[MAX_TICKS];
        int n = 0;
        for (int i = 0; i < MAX_TICKS; i++) {
            double v = first + i * step;
            if (!finite(v) || v > hi) break;
            out[n++] = v;
        }
        return java.util.Arrays.copyOf(out, n);
    }

    private static String fmt(double v) {
        if (v == 0) return "0";
        double a = Math.abs(v);
        if (a >= 1e5 || a < 1e-3) return String.format("%.1e", v);
        String s = String.format("%.3f", v);
        s = s.replaceAll("0+$", "");
        s = s.replaceAll("\\.$", "");
        return s;
    }
}
