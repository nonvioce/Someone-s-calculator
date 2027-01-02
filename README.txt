native-release — 私有可安装包（release，R8 + 发布签名）

commit: f6466d356afcd126ebe5598b06f02fc70c15479b
run: 53248700429
built: 2027-01-02T04:39:23Z
size: file-size=8689794 (8.69 MB decimal)
gate: OVER file-size=8689794 limit=6750000 delta=+1939794 (report-only)
badging: package: name='com.nonvioce.cal' versionCode='2044' versionName='2.1.2' platformBuildVersionName='16' platformBuildVersionCode='36' compileSdkVersion='36' compileSdkVersionCodename='16'
signer_sha256=50fb4b765285b39043df401833f3110c5fbf6678e80db05925e3ed1a99a64c55
signer_dn=CN=nonvioce, OU=Unknown, O=Unknown, L=Unknown, ST=Unknown, C=CN
tests: tests=518 failures=0 errors=0 skipped=0
giac: lib-size=10984432 host-lib-size=27187480 android_seconds=60 host_seconds=5
--- giac-probe ---
    GIAC_PROBE loaded=/home/runner/work/Someone-s-calculator/Someone-s-calculator/native/app/src/test/resources/native/linux-x86_64/libgiac_jni.so classpath_entries=114
    GIAC_PROBE limit (z-i)/(z^2+1) at i (361ms) :: limit((z-i)/(z^2+1), z, i) => 1/(2*i)
    GIAC_PROBE limit (z-1)^2*(1/(z-1)^2) (513ms) :: limit((z-1)^2*(1/(z-1)^2), z, 1) => 1
    GIAC_PROBE limit sin(z)/z at 0 (537ms) :: limit(sin(z)/z, z, 0) => 1
    GIAC_PROBE limit z^2/(z^2+1) at i (536ms) :: limit(z^2/(z^2+1), z, i) => infinity
    GIAC_PROBE limit 1/(z-1)^2 at 1 (570ms) :: limit((1/(z-1)^2), z, 1) => +infinity
    GIAC_PROBE limit (1/(z^2+1)) at i (445ms) :: limit((1/(z^2+1)), z, i) => infinity
    GIAC_PROBE limit exp(z)/z^5 at 0 (426ms) :: limit((exp(z)/z^5), z, 0) => infinity
    GIAC_PROBE limit z^5*exp(z)/z^5 at 0 (605ms) :: limit((z-(0))^5*((exp(z)/z^5)), z, (0)) => 1
    GIAC_PROBE limit (z-1)^2/(z-1)^2 at 1 (651ms) :: limit((z-(1))^2*((1/(z-1)^2)), z, (1)) => 1
    GIAC_PROBE evalbool abs (520ms) :: abs(1+i)<2 => true
    GIAC_PROBE evalf abs diff inside (471ms) :: evalf(abs((i)-(0))-abs(2), 12) => -1.0
    GIAC_PROBE evalf pi*i/2 (588ms) :: evalf(pi*i/2, 12) => 1.57079632679*i
    GIAC_PROBE evalf 2pii*(-i/2) (540ms) :: evalf(2*pi*i*(-i/2), 12) => 3.14159265359
    GIAC_PROBE evalf 2pii*(1/24) (645ms) :: evalf(2*pi*i*(1/24), 12) => 0.261799387799*i
    GIAC_PROBE evalf coord i (645ms) :: evalf([re((i)), im((i))], 12) => [0.0,1.0]
    GIAC_PROBE evalf coord -i (498ms) :: evalf([re((-i)), im((-i))], 12) => [0.0,-1.0]
    GIAC_PROBE residue 1/(z^2+1) at -i (536ms) :: residue(1/(z^2+1), z, -i) => 1/(-2*i)
    GIAC_PROBE evalf coord 1/(2*i) (687ms) :: evalf([re((1/(2*i))), im((1/(2*i)))], 12) => [0.0,-0.5]
    GIAC_PROBE evalf coord 2*pi*i/(2*i) (342ms) :: evalf(2*pi*i/(2*i), 12) => 3.14159265359
    GIAC_PROBE solve z^2+1=0 (778ms) :: solve(z^2+1=0, z) => []
    GIAC_PROBE solve z^2+1 (496ms) :: solve(z^2+1, z) => []
    GIAC_PROBE solve z^5=0 (658ms) :: solve(z^5=0, z) => list[0]
    GIAC_PROBE solve z^2+2z+5=0 (585ms) :: solve(z^2+2*z+5=0, z) => []
    GIAC_PROBE solve (z-1)^2(z+2)=0 (638ms) :: solve((z-1)^2*(z+2)=0, z) => list[-2,1]
    GIAC_PROBE cSolve z^2+1=0 (459ms) :: cSolve(z^2+1=0, z) => list[i,-i]
    GIAC_PROBE cSolve z^2+1 (544ms) :: cSolve(z^2+1, z) => list[i,-i]
    GIAC_PROBE cSolve z^2+2z+5=0 (495ms) :: cSolve(z^2+2*z+5=0, z) => list[-1+2*i,-1-2*i]
    GIAC_PROBE cSolve z^5=0 (441ms) :: cSolve(z^5=0, z) => list[0]
    GIAC_PROBE cSolve (z-1)^2(z+2)=0 (483ms) :: cSolve((z-1)^2*(z+2)=0, z) => list[-2,1]
    GIAC_PROBE cZeros z^2+1 (366ms) :: cZeros(z^2+1, z) => [-i,i]
    GIAC_PROBE proots [1,0,1] (528ms) :: proots([1,0,1]) => proots([1,0,1])
    GIAC_PROBE denom 1/(z^2+1) (676ms) :: denom(1/(z^2+1)) => z^2+1
    GIAC_PROBE denom exp(z)/z^5 (442ms) :: denom(exp(z)/z^5) => z^5
    GIAC_PROBE denom tan(z) (517ms) :: denom(tan(z)) => 1
    GIAC_PROBE numer 1/(z^2+1) (515ms) :: numer(1/(z^2+1)) => 1
    GIAC_PROBE numer exp(z)/z^5 (511ms) :: numer(exp(z)/z^5) => exp(z)
    GIAC_PROBE numer tan(z) (451ms) :: numer(tan(z)) => tan(z)
    GIAC_PROBE numer (z^2-1)/(z^2+1) (451ms) :: numer((z^2-1)/(z^2+1)) => z^2-1
    GIAC_PROBE denom sin(z)/z (386ms) :: denom(sin(z)/z) => z
    GIAC_PROBE factor z^2+1 (489ms) :: factor(z^2+1) => z^2+1
    GIAC_PROBE cSolve cos(z)=0 (445ms) :: cSolve(cos(z)=0, z) => list[-1/2*pi,1/2*pi]
    GIAC_PROBE denom tan2sincos tan(z) (418ms) :: denom(tan2sincos(tan(z))) => cos(z)
    GIAC_PROBE denom exp(1/z) (403ms) :: denom(exp(1/z)) => 1
    GIAC_PROBE numer exp(1/z) (455ms) :: numer(exp(1/z)) => exp(1/z)
    GIAC_PROBE denom sin(1/z) (386ms) :: denom(sin(1/z)) => 1
    GIAC_PROBE residue theorem full |z|=2 (499ms) :: 2*pi*i*(residue(1/(z^2+1), z, i)+residue(1/(z^2+1), z, -i)) => 0
    GIAC_PROBE evalf residue theorem full |z|=2 (431ms) :: evalf(2*pi*i*(residue(1/(z^2+1), z, i)+residue(1/(z^2+1), z, -i)), 12) => 0.0
    GIAC_PROBE residue theorem single pole i (534ms) :: 2*pi*i*residue(1/(z^2+1), z, i) => 2*pi*i/(2*i)
    GIAC_PROBE evalf residue theorem single pole i (591ms) :: evalf(2*pi*i*residue(1/(z^2+1), z, i), 12) => 3.14159265359
    GIAC_PROBE 2*pi*i*sum residue k=1..1 (432ms) :: evalf(2*pi*i*sum(residue(1/(z^2+1), z, k*i), k=1..1), 12) => 3.14159265359
    GIAC_PROBE sum 0..1 of subst (438ms) :: evalf(sum(subst(1/(z^2+1), z, k), k=0..1), 12) => 1.5
    GIAC_PROBE symbolic sum simpson n=16 R=2 (1297ms) :: evalf(sum(subst(1/((2*exp(i*t))^2+1)*(2*i*exp(i*t)), t, k*2*pi/16), k=0..15)*2*pi/16, 12) => 1.72331258098e-13-2.97922131676e-13*i
    GIAC_PROBE concrete simpson n=16 |z|=2 (422ms) :: evalf(((((2*pi))-((0)))/16)/3*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(0)*((((2*pi))-((0)))/16)), 15)+evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(16)*((((2*pi))-((0)))/16)), 15)+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(1)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(3)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(5)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(7)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(9)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(11)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(13)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(15)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(2)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(4)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(6)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(8)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(10)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(12)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((0)+(2)*exp(i*t)))*(i*(2)*exp(i*t))), t, (0)+(14)*((((2*pi))-((0)))/16)), 15))), 15) => -0.104636054940259e-14+0.697573699601726e-15*i
    GIAC_PROBE concrete simpson n=16 |z-i|=1 (455ms) :: evalf(((((2*pi))-((0)))/16)/3*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(0)*((((2*pi))-((0)))/16)), 15)+evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(16)*((((2*pi))-((0)))/16)), 15)+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(1)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(3)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(5)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(7)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(9)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(11)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(13)*((((2*pi))-((0)))/16)), 15))+4*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(15)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(2)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(4)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(6)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(8)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(10)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(12)*((((2*pi))-((0)))/16)), 15))+2*(evalf(subst((subst((1/(z^2+1)), z, ((i)+(1)*exp(i*t)))*(i*(1)*exp(i*t))), t, (0)+(14)*((((2*pi))-((0)))/16)), 15))), 15) => 3.13754991336773-0.244150794860604e-14*i
    GIAC_PROBE residue 1/(z^2+1) at i (425ms) :: residue(1/(z^2+1), z, i) => 1/(2*i)
    GIAC_PROBE evalf residue 1/(z^2+1) at i (413ms) :: evalf(residue(1/(z^2+1), z, i), 12) => -0.5*i
    GIAC_PROBE residue exp(z)/z^5 at 0 (418ms) :: residue(exp(z)/z^5, z, 0) => 1/24
    GIAC_PROBE evalf residue exp(z)/z^5 at 0 (398ms) :: evalf(residue(exp(z)/z^5, z, 0), 12) => 0.0416666666667
    GIAC_PROBE residue 1/(z-1)^2 at 1 (401ms) :: residue(1/(z-1)^2, z, 1) => 0
    GIAC_PROBE residue sin(z)/z at 0 (458ms) :: residue(sin(z)/z, z, 0) => 0
    GIAC_PROBE residue 1/(z(z-1)) at 0 (548ms) :: residue(1/(z*(z-1)), z, 0) => -1
    GIAC_PROBE residue 1/(z(z-1)) at 1 (326ms) :: residue(1/(z*(z-1)), z, 1) => 1
    GIAC_PROBE residue exp(z)/(z-1) at 1 (507ms) :: residue(exp(z)/(z-1), z, 1) => exp(1)
    GIAC_PROBE residue 1/(z^2+1) at 0 (492ms) :: residue(1/(z^2+1), z, 0) => 0
    GIAC_PROBE residue 1/(z^2+1) at 2i (455ms) :: residue(1/(z^2+1), z, 2*i) => 1/(4*i)
    GIAC_PROBE residue 1/z^2 at 0 (331ms) :: residue(1/z^2, z, 0) => 0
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
