# 函数逐一实测报告（批次 76）

测试：`native/app/src/test/java/com/nonvioce/cal/FunctionAuditTest.kt`（host Giac 1.2.4 JNI，linux-x86_64）。
判定：① 不报 ERROR；② 不原样返回未求值的函数调用；③ 合法符号精确值（`exp(1)`/`erf(1)`/`LambertW(1)`）要求 `evalf(..., 10)` 得到数值。

## 结果统计

- 函数面板：**123 / 123 通过**（含 3 个替换项：`BesselI→Psi`、`BesselK→LambertW`、`inter→remove`；1 个更名：`iquorem→quorem`；2 个写法修正：`prepend`、`rsolve`）。
- 常量：4 / 4 通过（`pi`→`pi`、`e`→`exp(1)`、`i`→`i`、`infinity`→`infinity`）。
- 键面函数键：`FunctionAuditTest.keypadFunctionPayloadsEvaluateOnHostGiac` 22 项全过（见文末）。
- 控制台命令表：`Batch76Test.consoleCommandsAndHelpAllPlanCleanly` 覆盖 9 个命令 + help 结构。

## 函数面板 123 项

| 函数名 | 样例输入 | 实际输出 | 状态 |
| --- | --- | --- | --- |
| `abs` | `abs(-3)` | `3` | PASS |
| `sign` | `sign(-4)` | `-1` | PASS |
| `max` | `max(25,35)` | `35` | PASS |
| `min` | `min(25,35)` | `25` | PASS |
| `sqrt` | `sqrt(50)` | `5*√2` | PASS |
| `surd` | `surd(8,3)` | `8^(1/3)` | PASS |
| `exp` | `exp(1)` | `exp(1) ⇒ evalf: 2.718281828` | PASS_SYMBOLIC（Giac 精确值保留 exp(1)，evalf 得数值） |
| `log` | `log(9)` | `ln(9)` | PASS |
| `log10` | `log10(100)` | `2` | PASS |
| `logb` | `logb(8,2)` | `3` | PASS |
| `floor` | `floor(-2.5)` | `-3` | PASS |
| `ceil` | `ceil(4.3)` | `5` | PASS |
| `round` | `round(2.5)` | `3` | PASS |
| `factorial` | `factorial(5)` | `120` | PASS |
| `binomial` | `binomial(5,2)` | `10` | PASS |
| `comb` | `comb(5,2)` | `10` | PASS |
| `evalf` | `evalf(pi,20)` | `3.1415926535897932385` | PASS |
| `approx` | `approx(pi)` | `3.14159265359` | PASS |
| `sin` | `sin(pi/2)` | `1` | PASS |
| `cos` | `cos(0)` | `1` | PASS |
| `tan` | `tan(pi/4)` | `1` | PASS |
| `cot` | `cot(pi/4)` | `1` | PASS |
| `sec` | `sec(0)` | `1` | PASS |
| `csc` | `csc(pi/2)` | `1` | PASS |
| `asin` | `asin(1)` | `pi/2` | PASS |
| `acos` | `acos(0)` | `1/2*pi` | PASS |
| `atan` | `atan(1)` | `pi/4` | PASS |
| `acot` | `acot(1)` | `pi/4` | PASS |
| `asec` | `asec(1)` | `0` | PASS |
| `acsc` | `acsc(2)` | `pi/6` | PASS |
| `trigexpand` | `trigexpand(sin(x+y))` | `sin(x)*cos(y)+cos(x)*sin(y)` | PASS |
| `trig2exp` | `trig2exp(sin(x))` | `(exp(i*x)-1/exp(i*x))/(2*i)` | PASS |
| `exp2trig` | `exp2trig(exp(i*x))` | `cos(x)+i*sin(x)` | PASS |
| `sinh` | `sinh(0)` | `0` | PASS |
| `cosh` | `cosh(0)` | `1` | PASS |
| `tanh` | `tanh(0)` | `0` | PASS |
| `asinh` | `asinh(0)` | `0` | PASS |
| `acosh` | `acosh(2)` | `ln(2+√3)` | PASS |
| `atanh` | `atanh(0)` | `0` | PASS |
| `diff` | `diff(x^3,x)` | `3*x^2` | PASS |
| `integrate` | `integrate(x^2,x)` | `x^3/3` | PASS |
| `limit` | `limit(sin(x)/x,x,0)` | `1` | PASS |
| `sum` | `sum(n,n,1,10)` | `55` | PASS |
| `product` | `product(n,n,1,5)` | `120` | PASS |
| `series` | `series(sin(x),x,0,5)` | `x-1/6*x^3+1/120*x^5+x^6*order_size(x)` | PASS |
| `dsolve` | `dsolve(y'=y,x,y)` | `c_0*exp(x)` | PASS |
| `rsolve` | `rsolve(u(n+1)=u(n)+1,u(n),u(0)=0)` | `[n]` | PASS（修写法：补初值条件 u(n)，原写法报 Bad Argument Type） |
| `laplace` | `laplace(e^(a*t),t,s)` | `-1/(a-s)` | PASS |
| `ilaplace` | `ilaplace(1/(s^2+1),s,t)` | `sin(t)` | PASS |
| `expand` | `expand((x+1)^2)` | `x^2+2*x+1` | PASS |
| `factor` | `factor(x^4-1)` | `(x-1)*(x+1)*(x^2+1)` | PASS |
| `simplify` | `simplify(4*atan(1/5)-atan(1/239))` | `1/4*pi` | PASS |
| `normal` | `normal(2*x*2)` | `4*x` | PASS |
| `ratnormal` | `ratnormal((x^2-1)/(x-1))` | `x+1` | PASS |
| `partfrac` | `partfrac(x/(4-x^2))` | `-1/2/(x-2)-1/2/(x+2)` | PASS |
| `collect` | `collect(x^2-4)` | `(x-2)*(x+2)` | PASS |
| `numer` | `numer(1/(x+1))` | `1` | PASS |
| `denom` | `denom(1/(x+1))` | `x+1` | PASS |
| `coeff` | `coeff(x^2+3*x+2,x)` | `[1,3,2]` | PASS |
| `coeffs` | `coeffs(x^2+3*x+2,x)` | `[1,3,2]` | PASS |
| `resultant` | `resultant(x^2-1,x+2,x)` | `3` | PASS |
| `subst` | `subst(x^2+1,x=3)` | `10` | PASS |
| `solve` | `solve(x^2-1,x)` | `list[-1,1]` | PASS |
| `fsolve` | `fsolve(cos(x)=x,x,0.7)` | `0.739085133215` | PASS |
| `zeros` | `zeros(x^2-4,x)` | `[2,-2]` | PASS |
| `linsolve` | `linsolve([x+y=1,x-y=0],[x,y])` | `[1/2,1/2]` | PASS |
| `proot` | `proot(x^2-1)` | `[-1.0,1.0]` | PASS |
| `realroot` | `realroot(x^2-2)` | `[[-2*√2/2,1],[2*√2/2,1]]` | PASS |
| `det` | `det([[1,2],[3,4]])` | `-2` | PASS |
| `inverse` | `inverse([[1,2],[3,4]])` | `[[-2,1],[3/2,-1/2]]` | PASS |
| `transpose` | `transpose([[1,2],[3,4]])` | `matrix[[1,3],[2,4]]` | PASS |
| `eigenvals` | `eigenvals([[1,2],[3,4]])` | `(√33+5)/2,(-√33+5)/2` | PASS |
| `eigenvectors` | `eigenvectors([[1,2],[3,4]])` | `[[√33-3,-√33-3],[6,6]]` | PASS |
| `matpow` | `matpow([[1,1],[0,1]],3)` | `[[1,3],[0,1]]` | PASS |
| `rank` | `rank([[1,2],[2,4]])` | `1` | PASS |
| `trace` | `trace([[1,2],[3,4]])` | `5` | PASS |
| `norm` | `norm([1,2,3])` | `√14` | PASS |
| `identity` | `identity(3)` | `matrix[[1,0,0],[0,1,0],[0,0,1]]` | PASS |
| `rref` | `rref([[1,2],[3,4]])` | `[[1,0],[0,1]]` | PASS |
| `dot` | `dot([1,2],[3,4])` | `11` | PASS |
| `cross` | `cross([1,2,3],[4,5,6])` | `[-3,6,-3]` | PASS |
| `charpoly` | `charpoly([[1,2],[3,4]],x)` | `x^2-5*x-2` | PASS |
| `gcd` | `gcd(45,75)` | `15` | PASS |
| `lcm` | `lcm(6,4)` | `12` | PASS |
| `irem` | `irem(17,5)` | `2` | PASS |
| `iquo` | `iquo(17,5)` | `3` | PASS |
| `idivis` | `idivis(36)` | `[1,2,3,4,6,9,12,18,36]` | PASS |
| `ifactor` | `ifactor(50)` | `2*5^2` | PASS |
| `isprime` | `isprime(1999)` | `true` | PASS |
| `nextprime` | `nextprime(100)` | `101` | PASS |
| `prevprime` | `prevprime(100)` | `97` | PASS |
| `ithprime` | `ithprime(10)` | `29` | PASS |
| `perm` | `perm(5,2)` | `20` | PASS |
| `Gamma` | `Gamma(5)` | `24` | PASS |
| `Beta` | `Beta(3,2)` | `1/12` | PASS |
| `Zeta` | `Zeta(2)` | `pi^2/6` | PASS |
| `erf` | `erf(1)` | `erf(1) ⇒ evalf: 0.8427007929` | PASS_SYMBOLIC（Giac 精确值保留 erf(1)，evalf 得数值） |
| `erfc` | `erfc(1)` | `1-erf(1)` | PASS |
| `BesselJ` | `BesselJ(0,1)` | `0.765197686558` | PASS |
| `BesselY` | `BesselY(0,1)` | `0.0882569642157` | PASS |
| `Psi` | `Psi(1)` | `-euler_gamma` | PASS（替换无法数值求值的 BesselI；digamma） |
| `LambertW` | `LambertW(1)` | `LambertW(1) ⇒ evalf: 0.5671432904` | PASS_SYMBOLIC（替换无法数值求值的 BesselK；evalf 得数值） |
| `bernoulli` | `bernoulli(4)` | `-1/30` | PASS |
| `mean` | `mean([1,2,3])` | `2` | PASS |
| `median` | `median([1,2,3])` | `2.0` | PASS |
| `variance` | `variance([1,2,3])` | `2/3` | PASS |
| `covariance` | `covariance([1,2,3],[2,4,6])` | `4/3` | PASS |
| `correlation` | `correlation([1,2,3],[2,4,6])` | `1` | PASS |
| `quantile` | `quantile([1,2,3,4],1/2)` | `2.0` | PASS |
| `size` | `size([1,2,3])` | `3` | PASS |
| `sort` | `sort([3,1,2])` | `[1,2,3]` | PASS |
| `revlist` | `revlist([1,2,3])` | `[3,2,1]` | PASS |
| `concat` | `concat([1,2],[3])` | `[1,2,3]` | PASS |
| `append` | `append([1,2],3)` | `[1,2,3]` | PASS |
| `prepend` | `prepend([1,2],0)` | `[0,1,2]` | PASS（修参数顺序：Giac 为 prepend(list,item)） |
| `remove` | `remove(2,[1,2,3])` | `[1,3]` | PASS（替换把列表当几何对象的 inter） |
| `seq` | `seq(x^2,x,1,5)` | `[1,4,9,16,25]` | PASS |
| `re` | `re(1+2*i)` | `1` | PASS |
| `im` | `im(1+2*i)` | `2` | PASS |
| `conj` | `conj(1+2*i)` | `1-2*i` | PASS |
| `arg` | `arg(1+i)` | `pi/4` | PASS |
| `pcar` | `pcar([[1,2],[3,4]])` | `poly1[1,-5,-2]` | PASS |
| `quorem` | `quorem(x^2+1,x-1)` | `[x+1,2]` | PASS（原 iquorem 仅支持整数，多项式带余除法改为 Giac quorem） |

## 4 个常量

| 常量 | 输入 | 实际输出 | 状态 |
| --- | --- | --- | --- |
| `pi` | `pi` | `pi` | PASS（Giac 符号常量） |
| `e` | `e` | `exp(1)` | PASS（Giac 符号常量） |
| `i` | `i` | `i` | PASS（Giac 符号常量） |
| `infinity` | `infinity` | `infinity` | PASS（Giac 符号常量） |

## 键面函数键（host Giac 实测）

| 键 | 调用 | 输出 |
| --- | --- | --- |
| `sin` | `sin(pi/2)` | `1` |
| `cos` | `cos(0)` | `1` |
| `tan` | `tan(pi/4)` | `1` |
| `ln → log` | `log(9)` | `ln(9)` |
| `lg → log10` | `log10(100)` | `2` |
| `sin 长按 asin` | `asin(1)` | `pi/2` |
| `cos 长按 acos` | `acos(0)` | `1/2*pi` |
| `tan 长按 atan` | `atan(1)` | `pi/4` |
| `solve` | `solve(x^2-1=0, x)` | `list[-1,1]` |
| `dx → diff` | `diff(x^3, x)` | `3*x^2` |
| `dx 长按 integrate` | `integrate(x^2, x)` | `x^3/3` |
| `Σ → sum` | `sum(n, n, 1, 10)` | `55` |
| `Σ 长按 product` | `product(n, n, 1, 5)` | `120` |
| `lim → limit` | `limit(sin(x)/x, x, 0)` | `1` |
| `√ → sqrt` | `sqrt(50)` | `5*√2` |
| `√ 长按 surd` | `surd(8, 3)` | `8^(1/3)` |
| `C → binomial` | `binomial(5, 2)` | `10` |
| `C 长按 P → perm` | `perm(5, 2)` | `20` |
| `i` | `i^2` | `-1` |
| `π → pi` | `pi` | `pi` |
| `π 长按 e` | `e` | `exp(1)` |
| `∞ → infinity` | `infinity` | `infinity` |

## `:=` 长按 `purge` 实测

| 输入 | 输出 | 说明 |
| --- | --- | --- |
| `a := 5` | `5` | 赋值 |
| `b := 7` | `7` | 赋值 |
| `a+b` | `12` | 验证 |
| `purge(a)` | `5` | 清除并返回旧值 |
| `a` | `a` | 已清除（回到未定义符号） |
| `purge(b)` | `7` | 清除并返回旧值 |
| `b` | `b` | 已清除 |
| `purge(a, c)` | `"No such variable a",3`（不报 ERROR） | 多变量清除（缺失项返回提示，已定义项被删） |
| `purge(x)` | `"No such variable x"` | 未定义变量不抛错 |
| `perm(5,2)` | `20` | 排列数替代 FactorialPower |

## 发现并修复/替换的问题

- `FactorialPower(a,b)`：Giac 无此名，键面 C 长按改为 `perm(n,k)`（`perm(5,2)=20`），显示层不再显示成 `factorial`。
- `rsolve`：样例 `rsolve(u(n+1)=u(n)+1,u)` 报 Bad Argument Type → 改为 `rsolve(u(n+1)=u(n)+1,u(n),u(0)=0)`，输出 `[n]`。
- `prepend`：样例参数顺序颠倒报 Bad Argument Value → 改为 `prepend([1,2],0)`（Giac 为 `prepend(list,item)`），输出 `[0,1,2]`。
- `iquorem`：Giac 的 `iquorem` 仅支持整数（`iquorem(17,5)=[3,2]`），多项式带余除法应为 `quorem` → 面板更名 `quorem`（`quorem(x^2+1,x-1)=[x+1,2]`），同步 functions.json / signatures / Dart parity。
- `inter`：Giac 的 `inter` 是几何求交（列表被当作几何对象）→ 换成可用的列表函数 `remove`（`remove(2,[1,2,3])=[1,3]`）。
- `BesselI` / `BesselK`：Giac 1.2.4 只能返回未求值的 `BesselI(0,1)` / `BesselK(0,1)`，`evalf` 也无法数值化 → 换成可用的特殊函数 `Psi`（`Psi(1)=-euler_gamma`）与 `LambertW`（`evalf(LambertW(1),10)=0.5671432904`）。
- `exp(1)` / `erf(1)`：属 Giac 合法精确符号值，`evalf` 分别得 `2.718281828` / `0.8427007929`，保留。
- `surd(8,3)` 返回 `8^(1/3)`、`sqrt(50)` 返回 `5*√2`：Giac 精确形式，`evalf` 得 `2.0` / `7.071067812`，保留。
