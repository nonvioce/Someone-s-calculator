native-apk — 私有可安装包（debug）

commit: 30a8e694fdd4c83f10ed215a8569b50a7efa4a77
run: 49635062084
built: 2026-12-15T20:07:38Z
size: file-size=23642988 (22.55 MB)
badging: package: name='com.nonvioce.cal' versionCode='2020' versionName='1.2.0-beta.12-debug' platformBuildVersionName='16' platformBuildVersionCode='36' compileSdkVersion='36' compileSdkVersionCodename='16'

说明：
  · debug 变体（versionName 带 -debug），applicationId 与正式版一致。
  · 仅用于体积/安装验证；不是 GitHub Release，没有 tag，不参与 App 内更新检查。
  · 安装：adb install -r app-debug.apk
  · 本分支每次 CI 成功后被 force-push 覆盖，只保留最新一包。
