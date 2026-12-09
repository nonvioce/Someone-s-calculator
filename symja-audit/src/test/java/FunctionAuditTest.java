import org.junit.jupiter.api.Test;
import org.matheclipse.core.eval.ExprEvaluator;
import org.matheclipse.core.interfaces.IExpr;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 全函数审计基线：把 functions.json 里每条 example 丢进和 App 同版本的 Symja 内核求值。
 *
 * <p>判 FAIL 的四种情况（对应老板说的「这个函数根本没用」）：
 * <ul>
 *   <li>抛异常 —— 内核直接报错；</li>
 *   <li>结果为空 —— 什么都没算出来；</li>
 *   <li>结果原样是 {@code Name[...]} —— Symja 里没实现这个函数，原样吐回；</li>
 *   <li>不满足 expect —— 算出来了但不是那个东西。</li>
 * </ul>
 *
 * <p>pending 的条目跳过；本批次补齐后 functions.json 里 pending 已是 0，
 * 这个开关留着是给以后往表里加新函数时先占位用。
 *
 * <p>为什么不用 JSON 库：审计工程刻意只依赖 matheclipse-core 和 JUnit，
 * 而 functions.json 的结构固定（对象数组 + 字符串/布尔/null），
 * 一个几十行的扫描器足够，引入 Jackson 反而多一处版本漂移的风险。
 */
class FunctionAuditTest {

    /** 一条审计条目。 */
    private record Entry(String name, String help, String example, String expect, boolean pending) {}

    /**
     * 一条失败：{@code kind} 是归类（未实现 / 抛异常 / 结果为空 / 不满足 expect），
     * {@code detail} 是给人看的明细。
     *
     * <p>拆成两段是因为 Hermes 要的是「按原因归类」的清单：
     * 未实现的那批是要去补内核实现的，抛异常的那批多半是参数写法问题，
     * 混在一坨里就得人肉再分一遍。
     */
    private record Fail(String kind, String detail) {}

    @Test
    void auditAllFunctions() throws IOException {
        List<Entry> entries = loadEntries();
        ExprEvaluator evaluator = new ExprEvaluator(false, (short) 100);

        List<String> failures = new ArrayList<>();
        // LinkedHashMap：汇总里各类别按「第一次出现」的顺序排，别每次跑出来顺序都不一样
        Map<String, List<String>> byKind = new LinkedHashMap<>();
        int total = 0;

        for (Entry e : entries) {
            if (e.pending()) continue;
            total++;

            Fail fail = check(evaluator, e);
            if (fail == null) continue;

            failures.add("FAIL " + e.name() + ": " + fail.detail());
            System.out.println("FAIL " + e.name() + ": " + fail.detail());

            // 抛异常那类带上 example：光看函数名猜不出是哪种调用姿势把它弄崩的
            String label = "抛异常".equals(fail.kind()) ? e.name() + "(" + e.example() + ")" : e.name();
            byKind.computeIfAbsent(fail.kind(), k -> new ArrayList<>()).add(label);
        }

        System.out.println("AUDIT SUMMARY: fail=" + failures.size() + "/" + total);
        for (Map.Entry<String, List<String>> g : byKind.entrySet()) {
            System.out.println("  - " + g.getKey() + ": " + String.join(", ", g.getValue()));
        }

        assertEquals(0, failures.size(), "审计失败 " + failures.size() + " 条，详见上方 FAIL 行");
    }

    /** 通过返回 null，否则返回带归类的失败。 */
    private Fail check(ExprEvaluator evaluator, Entry e) {
        String result;
        try {
            // evaluate(String) 返回 IExpr，且解析失败时可能为 null；
            // 判定仍然基于文本，所以在这里统一转成字符串（保留 null 以命中「结果为空」）。
            IExpr evaluated = evaluator.evaluate(e.example());
            result = evaluated == null ? null : evaluated.toString();
        } catch (Throwable t) {
            return new Fail("抛异常", t.getClass().getSimpleName() + ": " + t.getMessage());
        }

        if (result == null || result.isBlank()) {
            return new Fail("结果为空", "example=" + e.example());
        }

        // 未实现：Symja 把没实现的函数原样吐回，形如 `Foo[x]`。
        // 只比函数头 —— 参数被化简过也可能只剩头部一样。
        if (result.startsWith(e.name() + "[")) {
            return new Fail("未实现(原样返回)", result);
        }

        if (e.expect() != null && !result.contains(e.expect())) {
            return new Fail("不满足 expect", "结果 " + result + " 里没有期望片段 \"" + e.expect() + "\"");
        }

        return null;
    }

    // ------------------------------------------------------------------ 读 JSON

    private List<Entry> loadEntries() throws IOException {
        String json;
        try (InputStream in = getClass().getResourceAsStream("/functions.json")) {
            if (in == null) throw new IOException("找不到 /functions.json");
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        return parseEntries(json);
    }

    /**
     * 极简 JSON 扫描：只认 functions.json 这种「对象数组 + 字符串/布尔/null」。
     *
     * <p>**必须跳过字符串里的引号和花括号** —— example 本身满是
     * {@code Sum[k, {k, 1, 10}]} 这种写法，按括号配平数会被带跑。
     * 认不出来就抛异常：宁可审计跑不起来，也不要悄悄少读几条。
     */
    private List<Entry> parseEntries(String json) {
        List<Entry> out = new ArrayList<>();
        Cursor c = new Cursor(json);

        c.skipWs();
        c.expect('[');
        c.skipWs();
        if (c.peek() == ']') return out; // 空数组

        while (true) {
            c.skipWs();
            Map<String, Object> obj = readObject(c);
            out.add(new Entry(
                    str(obj.get("name")),
                    str(obj.get("help")),
                    str(obj.get("example")),
                    str(obj.get("expect")),
                    Boolean.TRUE.equals(obj.get("pending"))));

            c.skipWs();
            char ch = c.next();
            if (ch == ',') continue;
            if (ch == ']') break;
            throw new IllegalArgumentException("数组里出现意外字符 '" + ch + "' @" + c.pos);
        }
        return out;
    }

    private String str(Object o) {
        return o == null ? null : o.toString();
    }

    private Map<String, Object> readObject(Cursor c) {
        Map<String, Object> map = new LinkedHashMap<>();
        c.expect('{');
        c.skipWs();
        if (c.peek() == '}') {
            c.next();
            return map;
        }
        while (true) {
            c.skipWs();
            String key = readString(c);
            c.skipWs();
            c.expect(':');
            c.skipWs();
            map.put(key, readValue(c));

            c.skipWs();
            char ch = c.next();
            if (ch == ',') continue;
            if (ch == '}') break;
            throw new IllegalArgumentException("对象里出现意外字符 '" + ch + "' @" + c.pos);
        }
        return map;
    }

    private Object readValue(Cursor c) {
        char ch = c.peek();
        if (ch == '"') return readString(c);
        if (c.s.startsWith("true", c.pos)) {
            c.pos += 4;
            return Boolean.TRUE;
        }
        if (c.s.startsWith("false", c.pos)) {
            c.pos += 5;
            return Boolean.FALSE;
        }
        if (c.s.startsWith("null", c.pos)) {
            c.pos += 4;
            return null;
        }
        throw new IllegalArgumentException("不支持的 JSON 值 @" + c.pos);
    }

    private String readString(Cursor c) {
        c.expect('"');
        StringBuilder sb = new StringBuilder();
        while (true) {
            char ch = c.next();
            if (ch == '"') break;
            if (ch == '\\') {
                char n = c.next();
                switch (n) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case 'u' -> {
                        String hex = c.s.substring(c.pos, c.pos + 4);
                        c.pos += 4;
                        sb.append((char) Integer.parseInt(hex, 16));
                    }
                    default -> sb.append(n); // \" \\ \/ 都原样落成那个字符
                }
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /** 带位置的扫描游标。 */
    private final class Cursor {
        final String s;
        int pos;

        Cursor(String s) {
            this.s = s;
        }

        void skipWs() {
            while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
        }

        char peek() {
            if (pos >= s.length()) throw new IllegalArgumentException("JSON 意外结束");
            return s.charAt(pos);
        }

        char next() {
            char ch = peek();
            pos++;
            return ch;
        }

        void expect(char want) {
            char ch = next();
            if (ch != want) {
                throw new IllegalArgumentException("期望 '" + want + "' 实际 '" + ch + "' @" + (pos - 1));
            }
        }
    }
}
