native-release — 私有可安装包（release，R8 + 发布签名）

commit: ed636b8bbfc80b75597d7474cf021a3a22f3a379
run: 49973514511
built: 2026-12-17T04:16:42Z
size: file-size=6361069 (6.36 MB decimal)
gate: PASS file-size=6361069 limit=6750000 delta=-388931
badging: package: name='com.nonvioce.cal' versionCode='2024' versionName='1.2.1' platformBuildVersionName='16' platformBuildVersionCode='36' compileSdkVersion='36' compileSdkVersionCodename='16'
signer_sha256=50fb4b765285b39043df401833f3110c5fbf6678e80db05925e3ed1a99a64c55
signer_dn=CN=nonvioce, OU=Unknown, O=Unknown, L=Unknown, ST=Unknown, C=CN
tests: tests=369 failures=0 errors=0 skipped=0

说明：
  · release 变体（R8 开启、isShrinkResources 开启），applicationId=com.nonvioce.cal。
  · 使用与 build-apk.yml 相同的发布签名 Secrets 签名；cert SHA-256 已与 key.jks 比对一致。
  · 不是 GitHub Release，没有 tag，不参与 App 内更新检查。
  · 安装：adb install -r app-release.apk（与 beta.10 同包名同发布 key，versionCode 更高，理论可覆盖安装）
  · 本分支每次 CI 成功后被 force-push 覆盖，只保留最新一包。
