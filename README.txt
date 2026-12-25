native-release — 私有可安装包（release，R8 + 发布签名）

commit: 34991966bad0a36a8e76ff7ec97b9027aa76e477
run: 51720979167
built: 2026-12-25T04:03:24Z
size: file-size=15193050 (15.19 MB decimal)
gate: OVER file-size=15193050 limit=6750000 delta=+8443050 (report-only)
badging: package: name='com.nonvioce.cal' versionCode='2038' versionName='2.0.3' platformBuildVersionName='16' platformBuildVersionCode='36' compileSdkVersion='36' compileSdkVersionCodename='16'
signer_sha256=50fb4b765285b39043df401833f3110c5fbf6678e80db05925e3ed1a99a64c55
signer_dn=CN=nonvioce, OU=Unknown, O=Unknown, L=Unknown, ST=Unknown, C=CN
tests: tests=455 failures=0 errors=0 skipped=0
giac: lib-size=12311032 host-lib-size=27187480 android_seconds=1 host_seconds=5
--- giac-probe ---
    GIAC_PROBE loaded=/home/runner/work/Someone-s-calculator/Someone-s-calculator/native/app/src/test/resources/native/linux-x86_64/libgiac_jni.so
    GIAC_PROBE limit(sin(x)/x, x, 0) = 1
    GIAC_PROBE laplace(e^(a*t), t, s) = -1/(a-s)
    GIAC_PROBE integrate(x^2, x) = x^3/3
    GIAC_PROBE solve(x^2-1=0, x) = list[-1,1]
    GIAC_PROBE solve(x^2-1, x) = list[-1,1]
    GIAC_PROBE latex(x^2-1) = x^{2}-1
    GIAC_PROBE diff(x^3, x) = 3*x^2
    GIAC_PROBE probe_x := 5 = 5
    GIAC_PROBE probe_x+1 = 6

说明：
  · release 变体（R8 开启、isShrinkResources 开启），applicationId=com.nonvioce.cal。
  · 使用与 build-apk.yml 相同的发布签名 Secrets 签名；cert SHA-256 已与 key.jks 比对一致。
  · 不是 GitHub Release，没有 tag，不参与 App 内更新检查。
  · 安装：adb install -r app-release.apk（与 beta.10 同包名同发布 key，versionCode 更高，理论可覆盖安装）
  · 本分支每次 CI 成功后被 force-push 覆盖，只保留最新一包。
