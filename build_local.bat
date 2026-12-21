@echo off
setlocal
set "INPUT_APK=%~1"
if "%INPUT_APK%"=="" set "INPUT_APK=work\gboard.apkm"
set "OUT_APK=%~2"
if "%OUT_APK%"=="" set "OUT_APK=work\Reiko.apk"
if not exist work mkdir work
if not exist "%INPUT_APK%" (
  echo Put gboard.apkm into %INPUT_APK%
  exit /b 1
)
set "MERGED=%INPUT_APK%"
if /i "%INPUT_APK:~-5%"==".apkm" (
  set "MERGED=work\gboard-merged.apk"
  if not exist work\APKEditor.jar curl -fsSL -L -o work\APKEditor.jar "https://github.com/REAndroid/APKEditor/releases/download/V1.4.9/APKEditor-1.4.9.jar"
  java -jar work\APKEditor.jar m -i "%INPUT_APK%" -o "%MERGED%" -validate-modules || exit /b 1
)
pushd pixelboard-patches
call gradlew.bat :patches:buildAndroid --no-daemon || (popd & exit /b 1)
popd
set "MPP_FILE="
for /f "delims=" %%F in ('dir /b /a-d /on "pixelboard-patches\patches\build\libs\patches-*.mpp"') do (
  echo %%F | findstr /i "sources javadoc" >nul || set "MPP_FILE=pixelboard-patches\patches\build\libs\%%F"
)
if not defined MPP_FILE (
  echo ERROR: No .mpp patch bundle found in pixelboard-patches\patches\build\libs\
  exit /b 1
)
java -Dpixelboard.includeUpdater=true -jar tools\patcher.jar patch --patches="%MPP_FILE%" --options-file=options.json --striplibs=arm64-v8a --out="%OUT_APK%" --result-file=work\patching-result.json "%MERGED%" || exit /b 1
echo Done: %OUT_APK%
endlocal
