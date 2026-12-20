@echo off
setlocal EnableExtensions EnableDelayedExpansion

rem ============================================================================
rem  Smart Medicine Dosing System - Android Build, Install & Run Script
rem ============================================================================

set "EXIT_CODE=0"
set "PROJECT_ROOT=%~dp0"
if "%PROJECT_ROOT:~-1%"=="\" set "PROJECT_ROOT=%PROJECT_ROOT:~0,-1%"

pushd "%PROJECT_ROOT%" >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Unable to access project directory: "%PROJECT_ROOT%"
    pause
    exit /b 1
)

echo.
echo ========================================
echo  SMART MEDICINE DOSING SYSTEM
echo  ANDROID BUILD AND RUN
echo ========================================
echo.
echo Project Root: "%PROJECT_ROOT%"
echo.

rem ============================================================================
rem [1/6] Checking development environment
rem ============================================================================
echo [1/6] Checking development environment
echo ----------------------------------------

rem 1a. Verify Android project root
if not exist "settings.gradle.kts" if not exist "settings.gradle" (
    echo [ERROR] Not an Android Gradle project root: settings.gradle[.kts] not found.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
if not exist "build.gradle.kts" if not exist "build.gradle" (
    echo [ERROR] Root build.gradle[.kts] not found in "%PROJECT_ROOT%".
    set "EXIT_CODE=1"
    goto :end_with_pause
)

rem 1b. Detect Android application module from settings.gradle[.kts]
set "APP_MODULE="
call :detect_app_module
if not defined APP_MODULE (
    echo [ERROR] Could not detect an Android application module from settings.gradle[.kts].
    set "EXIT_CODE=1"
    goto :end_with_pause
)
echo   - Application module : %APP_MODULE%

rem 1c. Verify Gradle wrapper files
if not exist "gradlew.bat" (
    echo [ERROR] Gradle wrapper script "gradlew.bat" is missing in project root.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
if not exist "gradle\wrapper\gradle-wrapper.jar" (
    echo [ERROR] Gradle wrapper JAR "gradle\wrapper\gradle-wrapper.jar" is missing.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
if not exist "gradle\wrapper\gradle-wrapper.properties" (
    echo [ERROR] Gradle wrapper properties "gradle\wrapper\gradle-wrapper.properties" is missing.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
echo   - Gradle wrapper     : OK (gradlew.bat)

rem 1d. Detect Java JDK (JDK 17 or newer required for Android Gradle Plugin)
set "VALID_JAVA_HOME="
set "VALID_JAVA_VER="
call :detect_java_jdk
if not defined VALID_JAVA_HOME (
    echo.
    echo [ERROR] Compatible Java JDK ^(JDK 17+^) not found.
    echo         Please install JDK 17+ or Android Studio, or set JAVA_HOME to a valid JDK directory.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
set "JAVA_HOME=%VALID_JAVA_HOME%"
set "PATH=%JAVA_HOME%\bin;%PATH%"
echo   - Java JDK           : %VALID_JAVA_VER% ^("%JAVA_HOME%"^)

rem 1e. Detect Android SDK
set "ANDROID_SDK_DIR="
call :detect_android_sdk
if not defined ANDROID_SDK_DIR (
    echo.
    echo [ERROR] Android SDK is not configured or could not be located.
    echo         Checked local.properties, ANDROID_HOME, ANDROID_SDK_ROOT, and %%LOCALAPPDATA%%\Android\Sdk.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
set "ANDROID_HOME=%ANDROID_SDK_DIR%"
set "ANDROID_SDK_ROOT=%ANDROID_SDK_DIR%"
echo   - Android SDK        : "%ANDROID_SDK_DIR%"

rem 1f. Detect initial package name and launcher activity from project configuration
set "APP_PACKAGE="
set "LAUNCHER_ACTIVITY="
call :detect_package_and_activity_from_source
echo   - Package name       : %APP_PACKAGE%
echo   - Launcher activity  : %LAUNCHER_ACTIVITY%
echo.

rem ============================================================================
rem [2/6] Building Android application
rem ============================================================================
echo [2/6] Building Android application
echo ----------------------------------------
echo Running: gradlew.bat assembleDebug
echo.

call "%PROJECT_ROOT%\gradlew.bat" assembleDebug
if errorlevel 1 (
    echo.
    echo ========================================
    echo  BUILD FAILED
    echo ========================================
    echo [ERROR] Gradle build failed. Review the compiler/Gradle output above.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
echo.

rem ============================================================================
rem [3/6] Verifying APK
rem ============================================================================
echo [3/6] Verifying APK
echo ----------------------------------------

set "APK_PATH="
call :locate_debug_apk
if not defined APK_PATH (
    echo [ERROR] Build finished, but debug APK was not found under "%APP_MODULE%\build\outputs\apk\debug".
    set "EXIT_CODE=1"
    goto :end_with_pause
)
if not exist "%APK_PATH%" (
    echo [ERROR] Verified APK path does not exist: "%APK_PATH%"
    set "EXIT_CODE=1"
    goto :end_with_pause
)
for %%F in ("%APK_PATH%") do set "APK_SIZE=%%~zF"
if "%APK_SIZE%"=="0" (
    echo [ERROR] Generated APK is 0 bytes: "%APK_PATH%"
    set "EXIT_CODE=1"
    goto :end_with_pause
)

rem Double-check package & launcher activity directly from compiled APK via aapt2 if available
call :inspect_apk_with_aapt2 "%APK_PATH%"

echo   - Debug APK verified : "%APK_PATH%"
echo   - APK Size           : %APK_SIZE% bytes
echo   - Verified Package   : %APP_PACKAGE%
echo   - Verified Activity  : %LAUNCHER_ACTIVITY%
echo.

rem ============================================================================
rem [4/6] Checking Android device
rem ============================================================================
echo [4/6] Checking Android device
echo ----------------------------------------

set "ADB_EXE="
call :locate_adb
if not defined ADB_EXE (
    echo [WARNING] ADB executable ^(adb.exe^) was not found in PATH or Android SDK platform-tools.
    echo           Install Android SDK Platform-Tools to deploy automatically via USB/Emulator.
    echo.
    call :print_build_success_banner
    echo APPLICATION STATUS:
    echo   Built successfully. ADB not found; waiting for manual installation.
    echo.
    echo MANUAL INSTALL INSTRUCTIONS:
    echo   Copy "%APK_PATH%" to your Android phone and open it to install,
    echo   or install Android SDK Platform-Tools and run:
    echo   adb install -r "%APK_PATH%"
    echo ========================================
    set "EXIT_CODE=0"
    goto :end_with_pause
)
echo   - ADB executable     : "%ADB_EXE%"

set "DEVICE_COUNT=0"
set "UNAUTH_COUNT=0"
set "OFFLINE_COUNT=0"

for /f "usebackq tokens=1,2" %%S in (`"%ADB_EXE%" devices 2^>nul`) do (
    if /i not "%%S"=="List" if not "%%S"=="*" (
        if /i "%%T"=="device" (
            set /a DEVICE_COUNT+=1
            set "DEV_SERIAL_!DEVICE_COUNT!=%%S"
        ) else if /i "%%T"=="unauthorized" (
            set /a UNAUTH_COUNT+=1
        ) else if /i "%%T"=="offline" (
            set /a OFFLINE_COUNT+=1
        )
    )
)

if !DEVICE_COUNT! EQU 0 (
    echo   - Connected devices  : 0 ready
    if !UNAUTH_COUNT! GTR 0 echo   [NOTICE] !UNAUTH_COUNT! device^(s^) unauthorized. Check your phone screen and tap "Allow USB debugging".
    if !OFFLINE_COUNT! GTR 0 echo   [NOTICE] !OFFLINE_COUNT! device^(s^) offline. Try reconnecting USB cable or restarting emulator.
    echo.
    call :print_build_success_banner
    echo APPLICATION STATUS:
    echo   Waiting for device connection.
    echo.
    echo TO CONNECT A PHONE OR EMULATOR:
    echo   1. Enable Developer Options and USB Debugging on your Android device,
    echo      then connect via USB and accept the debugging prompt.
    echo   2. Or start an Android Virtual Device ^(Emulator^) from Android Studio.
    echo   3. Re-run run.bat, or install manually with:
    echo      "%ADB_EXE%" install -r "%APK_PATH%"
    echo ========================================
    set "EXIT_CODE=0"
    goto :end_with_pause
)

set "SELECTED_DEVICE="
if !DEVICE_COUNT! EQU 1 (
    set "SELECTED_DEVICE=!DEV_SERIAL_1!"
    echo   - Selected device    : !SELECTED_DEVICE!
) else (
    call :select_multiple_device
)
echo.

rem ============================================================================
rem [5/6] Installing APK
rem ============================================================================
echo [5/6] Installing APK
echo ----------------------------------------
echo Installing onto "%SELECTED_DEVICE%"...

"%ADB_EXE%" -s "%SELECTED_DEVICE%" install -r "%APK_PATH%"
if errorlevel 1 (
    echo.
    echo [ERROR] APK installation failed on device "%SELECTED_DEVICE%".
    echo         If an older debug build with a different signature is installed,
    echo         uninstall the existing app from the device and retry.
    echo.
    echo APK LOCATION:
    echo   "%APK_PATH%"
    set "EXIT_CODE=1"
    goto :end_with_pause
)
echo   - Installation       : SUCCESS
echo.

rem ============================================================================
rem [6/6] Launching application
rem ============================================================================
echo [6/6] Launching application
echo ----------------------------------------

if not defined APP_PACKAGE (
    echo [ERROR] Package name could not be determined for launch.
    set "EXIT_CODE=1"
    goto :end_with_pause
)
if not defined LAUNCHER_ACTIVITY (
    echo [ERROR] Launcher activity could not be determined for launch.
    set "EXIT_CODE=1"
    goto :end_with_pause
)

set "LAUNCH_COMPONENT=%APP_PACKAGE%/%LAUNCHER_ACTIVITY%"
echo Launching component: %LAUNCH_COMPONENT%

set "LAUNCH_ERR=0"
set "LAUNCH_TMP=%TEMP%\smartdosing_launch_%RANDOM%.log"
"%ADB_EXE%" -s "%SELECTED_DEVICE%" shell am start -W -n "%LAUNCH_COMPONENT%" > "%LAUNCH_TMP%" 2>&1
if errorlevel 1 set "LAUNCH_ERR=1"
type "%LAUNCH_TMP%"
findstr /i /c:"Error:" /c:"Exception" /c:"does not exist" "%LAUNCH_TMP%" >nul 2>&1
if not errorlevel 1 set "LAUNCH_ERR=1"
del /q "%LAUNCH_TMP%" >nul 2>&1

if "!LAUNCH_ERR!"=="1" (
    echo.
    echo [ERROR] Application failed to launch on "%SELECTED_DEVICE%".
    echo         Component: %LAUNCH_COMPONENT%
    set "EXIT_CODE=1"
    goto :end_with_pause
)

echo.
call :print_build_success_banner
echo APPLICATION STATUS:
echo   Installed and launched successfully on "%SELECTED_DEVICE%".
echo ========================================
set "EXIT_CODE=0"
goto :end_with_pause

rem ============================================================================
rem Helper Subroutines
rem ============================================================================

:print_build_success_banner
echo ========================================
echo  BUILD SUCCESSFUL
echo ========================================
echo.
echo APK LOCATION:
echo   "%APK_PATH%"
echo.
goto :eof

:select_multiple_device
echo   - Multiple devices detected:
for /l %%I in (1,1,!DEVICE_COUNT!) do (
    set "DEV_MODEL="
    for /f "usebackq delims=" %%M in (`"%ADB_EXE%" -s "!DEV_SERIAL_%%I!" shell getprop ro.product.model 2^>nul`) do set "DEV_MODEL=%%M"
    if defined DEV_MODEL (
        echo     [%%I] !DEV_SERIAL_%%I! ^(!DEV_MODEL!^)
    ) else (
        echo     [%%I] !DEV_SERIAL_%%I!
    )
)
echo.
:prompt_device
set "USER_CHOICE="
set /p "USER_CHOICE=Enter device number [1-!DEVICE_COUNT!]: "
if not defined USER_CHOICE goto :prompt_device
for /f "delims=0123456789" %%X in ("!USER_CHOICE!") do (
    echo Invalid selection. Enter a number between 1 and !DEVICE_COUNT!.
    goto :prompt_device
)
if !USER_CHOICE! LSS 1 (
    echo Selection out of range.
    goto :prompt_device
)
if !USER_CHOICE! GTR !DEVICE_COUNT! (
    echo Selection out of range.
    goto :prompt_device
)
for %%K in (!USER_CHOICE!) do set "SELECTED_DEVICE=!DEV_SERIAL_%%K!"
echo   - Selected device    : !SELECTED_DEVICE!
goto :eof

:detect_app_module
set "SETTINGS_FILE="
if exist "settings.gradle.kts" set "SETTINGS_FILE=settings.gradle.kts"
if not defined SETTINGS_FILE if exist "settings.gradle" set "SETTINGS_FILE=settings.gradle"
if not defined SETTINGS_FILE goto :eof

for /f "usebackq delims=" %%L in (`findstr /i "include" "%SETTINGS_FILE%"`) do (
    if not defined APP_MODULE call :parse_settings_include_line "%%L"
)
goto :eof

:parse_settings_include_line
set "LINE=%~1"
set "LINE=!LINE:include(= !"
set "LINE=!LINE:include = !"
set "LINE=!LINE:)= !"
set "LINE=!LINE:"= !"
set "LINE=!LINE:'= !"
set "LINE=!LINE:,= !"
for %%M in (!LINE!) do (
    if not defined APP_MODULE (
        set "MOD=%%M"
        if "!MOD:~0,1!"==":" set "MOD=!MOD:~1!"
        set "MOD_DIR=!MOD::=\!"
        if exist "!MOD_DIR!\build.gradle.kts" (
            findstr /i /c:"com.android.application" /c:"android-application" /c:"applicationId" "!MOD_DIR!\build.gradle.kts" >nul 2>&1
            if not errorlevel 1 set "APP_MODULE=!MOD_DIR!"
        ) else if exist "!MOD_DIR!\build.gradle" (
            findstr /i /c:"com.android.application" /c:"applicationId" "!MOD_DIR!\build.gradle" >nul 2>&1
            if not errorlevel 1 set "APP_MODULE=!MOD_DIR!"
        )
    )
)
goto :eof

:detect_java_jdk
if defined JAVA_HOME (
    call :try_java_candidate "%JAVA_HOME%"
    if defined VALID_JAVA_HOME goto :eof
)

for /f "usebackq delims=" %%J in (`where java 2^>nul`) do (
    if not defined VALID_JAVA_HOME (
        for %%P in ("%%~dpJ..") do call :try_java_candidate "%%~fP"
    )
)
if defined VALID_JAVA_HOME goto :eof

call :try_java_candidate "%ProgramFiles%\Android\Android Studio\jbr"
if defined VALID_JAVA_HOME goto :eof

if defined ProgramFiles(x86) call :try_java_candidate "%ProgramFiles(x86)%\Android\Android Studio\jbr"
if defined VALID_JAVA_HOME goto :eof

call :try_java_candidate "%LOCALAPPDATA%\Programs\Android Studio\jbr"
if defined VALID_JAVA_HOME goto :eof

for %%B in ("%ProgramFiles%\Java" "%ProgramFiles%\Eclipse Adoptium" "%ProgramFiles%\Microsoft" "%USERPROFILE%\.jdks") do (
    if exist "%%~B" (
        for /d %%D in ("%%~B\jdk*") do (
            if not defined VALID_JAVA_HOME call :try_java_candidate "%%~fD"
        )
    )
)
goto :eof

:try_java_candidate
set "CAND=%~1"
if "%CAND%"=="" goto :eof
if not exist "%CAND%\bin\java.exe" goto :eof
if not exist "%CAND%\bin\javac.exe" goto :eof

set "JVER_TMP=%TEMP%\smartdosing_jver_%RANDOM%.tmp"
"%CAND%\bin\java.exe" -version > "%JVER_TMP%" 2>&1
set "JVER="
for /f "usebackq tokens=3" %%V in (`findstr /i "version" "%JVER_TMP%"`) do (
    if not defined JVER set "JVER=%%~V"
)
del /q "%JVER_TMP%" >nul 2>&1
if not defined JVER goto :eof

set "JMAJOR="
for /f "tokens=1,2 delims=." %%A in ("%JVER%") do (
    if "%%A"=="1" (
        set "JMAJOR=%%B"
    ) else (
        set "JMAJOR=%%A"
    )
)
if not defined JMAJOR goto :eof

for /f "delims=0123456789" %%Z in ("%JMAJOR%") do goto :eof
if %JMAJOR% GEQ 17 (
    set "VALID_JAVA_HOME=%CAND%"
    set "VALID_JAVA_VER=%JVER%"
)
goto :eof

:detect_android_sdk
if exist "local.properties" (
    for /f "usebackq tokens=1,* delims==" %%A in (`findstr /b /i "sdk.dir=" "local.properties"`) do (
        set "RAW_SDK=%%B"
        set "RAW_SDK=!RAW_SDK:\:=:!"
        set "RAW_SDK=!RAW_SDK:\\=\!"
        set "RAW_SDK=!RAW_SDK:/=\!"
        if exist "!RAW_SDK!\platforms" set "ANDROID_SDK_DIR=!RAW_SDK!"
    )
)
if defined ANDROID_SDK_DIR goto :eof

if defined ANDROID_HOME if exist "%ANDROID_HOME%\platforms" (
    set "ANDROID_SDK_DIR=%ANDROID_HOME%"
    goto :eof
)
if defined ANDROID_SDK_ROOT if exist "%ANDROID_SDK_ROOT%\platforms" (
    set "ANDROID_SDK_DIR=%ANDROID_SDK_ROOT%"
    goto :eof
)
if exist "%LOCALAPPDATA%\Android\Sdk\platforms" (
    set "ANDROID_SDK_DIR=%LOCALAPPDATA%\Android\Sdk"
    goto :eof
)
goto :eof

:detect_package_and_activity_from_source
set "MOD_GRADLE="
if exist "%APP_MODULE%\build.gradle.kts" set "MOD_GRADLE=%APP_MODULE%\build.gradle.kts"
if not defined MOD_GRADLE if exist "%APP_MODULE%\build.gradle" set "MOD_GRADLE=%APP_MODULE%\build.gradle"

if defined MOD_GRADLE (
    for /f "usebackq tokens=1,* delims== " %%A in (`findstr /i "applicationId" "%MOD_GRADLE%"`) do (
        if /i "%%A"=="applicationId" if not defined APP_PACKAGE (
            set "VAL=%%B"
            set "VAL=!VAL:"=!"
            set "VAL=!VAL:'=!"
            set "VAL=!VAL: =!"
            set "VAL=!VAL:(=!"
            set "VAL=!VAL:)=!"
            if not "!VAL!"=="" set "APP_PACKAGE=!VAL!"
        )
    )
    if not defined APP_PACKAGE (
        for /f "usebackq tokens=1,* delims== " %%A in (`findstr /i "namespace" "%MOD_GRADLE%"`) do (
            if /i "%%A"=="namespace" if not defined APP_PACKAGE (
                set "VAL=%%B"
                set "VAL=!VAL:"=!"
                set "VAL=!VAL:'=!"
                set "VAL=!VAL: =!"
                set "VAL=!VAL:(=!"
                set "VAL=!VAL:)=!"
                if not "!VAL!"=="" set "APP_PACKAGE=!VAL!"
            )
        )
    )
)

set "MANIFEST_FILE=%APP_MODULE%\src\main\AndroidManifest.xml"
if exist "%MANIFEST_FILE%" (
    set "CURR_ACT="
    set "FOUND_MAIN=0"
    set "FOUND_LAUNCHER=0"
    for /f "usebackq delims=" %%L in ("%MANIFEST_FILE%") do (
        call :scan_manifest_line "%%L"
    )
)

if defined LAUNCHER_ACTIVITY if defined APP_PACKAGE (
    if "!LAUNCHER_ACTIVITY:~0,1!"=="." (
        set "LAUNCHER_ACTIVITY=%APP_PACKAGE%!LAUNCHER_ACTIVITY!"
    ) else (
        if "!LAUNCHER_ACTIVITY:.=!"=="!LAUNCHER_ACTIVITY!" set "LAUNCHER_ACTIVITY=%APP_PACKAGE%.!LAUNCHER_ACTIVITY!"
    )
)
goto :eof

:scan_manifest_line
set "MLINE=%~1"
set "MLINE_SAFE=!MLINE:"='!"
if not "!MLINE_SAFE:<activity=!"=="!MLINE_SAFE!" (
    set "CURR_ACT="
    set "FOUND_MAIN=0"
    set "FOUND_LAUNCHER=0"
)
if not "!MLINE_SAFE:android:name=!"=="!MLINE_SAFE!" (
    if not defined CURR_ACT (
        for /f "tokens=2 delims='" %%N in ("!MLINE_SAFE:*android:name=!") do set "CURR_ACT=%%N"
    )
)
if not "!MLINE_SAFE:android.intent.action.MAIN=!"=="!MLINE_SAFE!" set "FOUND_MAIN=1"
if not "!MLINE_SAFE:android.intent.category.LAUNCHER=!"=="!MLINE_SAFE!" set "FOUND_LAUNCHER=1"
if "!FOUND_MAIN!"=="1" if "!FOUND_LAUNCHER!"=="1" if defined CURR_ACT if not defined LAUNCHER_ACTIVITY (
    set "LAUNCHER_ACTIVITY=!CURR_ACT!"
)
goto :eof

:locate_debug_apk
set "APK_OUT_DIR=%PROJECT_ROOT%\%APP_MODULE%\build\outputs\apk\debug"
set "META_FILE=%APK_OUT_DIR%\output-metadata.json"

if exist "%META_FILE%" (
    for /f "usebackq tokens=2 delims=:" %%A in (`findstr /i "outputFile" "%META_FILE%"`) do (
        set "FNAME=%%A"
        set "FNAME=!FNAME:"=!"
        set "FNAME=!FNAME:,=!"
        set "FNAME=!FNAME: =!"
        if exist "%APK_OUT_DIR%\!FNAME!" set "APK_PATH=%APK_OUT_DIR%\!FNAME!"
    )
    for /f "usebackq tokens=2 delims=:" %%I in (`findstr /i "applicationId" "%META_FILE%"`) do (
        set "MID=%%I"
        set "MID=!MID:"=!"
        set "MID=!MID:,=!"
        set "MID=!MID: =!"
        if not "!MID!"=="" set "APP_PACKAGE=!MID!"
    )
)

if not defined APK_PATH if exist "%APK_OUT_DIR%\%APP_MODULE%-debug.apk" (
    set "APK_PATH=%APK_OUT_DIR%\%APP_MODULE%-debug.apk"
)

if not defined APK_PATH if exist "%APK_OUT_DIR%\*.apk" (
    for /f "delims=" %%F in ('dir /b /a-d "%APK_OUT_DIR%\*.apk" 2^>nul') do (
        if not defined APK_PATH set "APK_PATH=%APK_OUT_DIR%\%%F"
    )
)
goto :eof

:inspect_apk_with_aapt2
set "TARGET_APK=%~1"
set "AAPT2_EXE="
if exist "%ANDROID_SDK_DIR%\build-tools" (
    for /d %%B in ("%ANDROID_SDK_DIR%\build-tools\*") do (
        if exist "%%~fB\aapt2.exe" set "AAPT2_EXE=%%~fB\aapt2.exe"
    )
)
if not defined AAPT2_EXE goto :eof

set "AAPT2_TMP=%TEMP%\smartdosing_aapt_%RANDOM%.tmp"
"%AAPT2_EXE%" dump badging "%TARGET_APK%" > "%AAPT2_TMP%" 2>nul
for /f "usebackq tokens=2 delims='" %%P in (`findstr /b "package:" "%AAPT2_TMP%"`) do (
    if not "%%P"=="" set "APP_PACKAGE=%%P"
)
for /f "usebackq tokens=2 delims='" %%A in (`findstr /b "launchable-activity:" "%AAPT2_TMP%"`) do (
    if not "%%A"=="" set "LAUNCHER_ACTIVITY=%%A"
)
del /q "%AAPT2_TMP%" >nul 2>&1
goto :eof

:locate_adb
for /f "usebackq delims=" %%A in (`where adb 2^>nul`) do (
    if not defined ADB_EXE set "ADB_EXE=%%A"
)
if defined ADB_EXE goto :eof

if exist "%ANDROID_SDK_DIR%\platform-tools\adb.exe" (
    set "ADB_EXE=%ANDROID_SDK_DIR%\platform-tools\adb.exe"
)
goto :eof

:end_with_pause
echo.
pause
popd >nul 2>&1
exit /b %EXIT_CODE%
