@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0"

set "PROJ=%~dp0"
set "SERVER=C:\Users\User\Desktop\HorrorGoatServer"
set "LIB=%SERVER%\libraries"
set "FORGE_VER=1.20.1-47.4.29"
set "FML_VER=1.20.1-47.4.29"

set "MC_SRG=%LIB%\net\minecraft\server\1.20.1-20230612.114412\server-1.20.1-20230612.114412-srg.jar"
set "FORGE_SERVER=%LIB%\net\minecraftforge\forge\%FORGE_VER%\forge-%FORGE_VER%-server.jar"
set "FORGE_UNI=%LIB%\net\minecraftforge\forge\%FORGE_VER%\forge-%FORGE_VER%-universal.jar"
set "FMLCORE=%LIB%\net\minecraftforge\fmlcore\%FML_VER%\fmlcore-%FML_VER%.jar"
set "FMLLOADER=%LIB%\net\minecraftforge\fmlloader\%FML_VER%\fmlloader-%FML_VER%.jar"
set "FORGESPI=%LIB%\net\minecraftforge\forgespi\7.0.1\forgespi-7.0.1.jar"
set "GSON=%LIB%\com\google\code\gson\gson\2.10.1\gson-2.10.1.jar"
set "LOG4J=%LIB%\org\apache\logging\log4j\log4j-api\2.19.0\log4j-api-2.19.0.jar"
set "SLF4J=%LIB%\org\slf4j\slf4j-api\2.0.1\slf4j-api-2.0.1.jar"
set "EVENTBUS=%LIB%\net\minecraftforge\eventbus\6.2.33\eventbus-6.2.33.jar"
set "JAVAFML=%LIB%\net\minecraftforge\javafmllanguage\%FML_VER%\javafmllanguage-%FML_VER%.jar"
set "MOJLOG=%LIB%\com\mojang\logging\1.1.1\logging-1.1.1.jar"
set "BRIGADIER=%LIB%\com\mojang\brigadier\1.1.8\brigadier-1.1.8.jar"
set "AUTHLIB=%LIB%\com\mojang\authlib\4.0.43\authlib-4.0.43.jar"
set "ART=%LIB%\net\minecraftforge\ForgeAutoRenamingTool\0.1.22\ForgeAutoRenamingTool-0.1.22-all.jar"

set "VCJAR="
for %%F in ("%SERVER%\mods\voicechat-forge-*.jar") do set "VCJAR=%%F"
if "%VCJAR%"=="" (
    echo Voicechat API jar not found in %SERVER%\mods - it is needed only to compile OptionalVoiceHook
    exit /b 1
)

set "BUILD=%PROJ%build"
set "DIST=%PROJ%dist"
set "JARNAME=entity0_unseen-forge-1.20.1-1.0.0.jar"
set "JAVA_SRC=%PROJ%src\main\java\com\entity0\unseen"
set "MAP_SRG=%PROJ%mapping\srg_official.tsrg"
set "MAP_OFF=%PROJ%mapping\official_srg.tsrg"

if exist "%BUILD%" rmdir /s /q "%BUILD%"
mkdir "%BUILD%\classes" "%BUILD%\official" "%BUILD%\out" "%DIST%" 2>nul
if not exist "%DIST%" mkdir "%DIST%"

echo [1/5] Remapping Minecraft and Forge jars to official names for compilation...
java -jar "%ART%" --input "%MC_SRG%" --output "%BUILD%\official\mc-official.jar" --map "%MAP_SRG%" --lib "%FORGE_UNI%" > "%BUILD%\art_mc.log" 2>&1
if errorlevel 1 (
    echo Failed to remap Minecraft jar, see %BUILD%\art_mc.log
    exit /b 1
)
java -jar "%ART%" --input "%FORGE_SERVER%" --output "%BUILD%\official\forge-official.jar" --map "%MAP_SRG%" --lib "%FORGE_UNI%" --lib "%BUILD%\official\mc-official.jar" > "%BUILD%\art_forge.log" 2>&1
if errorlevel 1 (
    echo Failed to remap Forge jar, see %BUILD%\art_forge.log
    exit /b 1
)

echo [2/5] Compiling...
set "CP=%BUILD%\official\forge-official.jar;%BUILD%\official\mc-official.jar;%FORGE_UNI%;%FMLCORE%;%FMLLOADER%;%FORGESPI%;%GSON%;%LOG4J%;%SLF4J%;%EVENTBUS%;%JAVAFML%;%MOJLOG%;%BRIGADIER%;%AUTHLIB%;%VCJAR%"
javac --release 17 -encoding UTF-8 -cp "%CP%" -d "%BUILD%\classes" "%JAVA_SRC%\Entity0UnseenMod.java" "%JAVA_SRC%\TensionDirector.java" "%JAVA_SRC%\FearBarManager.java" "%JAVA_SRC%\HorrorScenes.java" "%JAVA_SRC%\OptionalVoiceHook.java" "%JAVA_SRC%\ModConfig.java"
if errorlevel 1 (
    echo Compilation failed
    exit /b 1
)

echo [3/5] Remapping compiled classes back to SRG names...
jar cf "%BUILD%\classes-raw.jar" -C "%BUILD%\classes" .
if errorlevel 1 (
    echo Cannot pack classes
    exit /b 1
)
java -jar "%ART%" --input "%BUILD%\classes-raw.jar" --output "%BUILD%\classes-srg.jar" --map "%MAP_OFF%" --lib "%BUILD%\official\forge-official.jar" --lib "%BUILD%\official\mc-official.jar" --lib "%FORGE_UNI%" --lib "%FMLCORE%" --lib "%FMLLOADER%" --lib "%FORGESPI%" --lib "%GSON%" --lib "%LOG4J%" --lib "%SLF4J%" --lib "%EVENTBUS%" --lib "%JAVAFML%" --lib "%MOJLOG%" --lib "%BRIGADIER%" --lib "%AUTHLIB%" --lib "%VCJAR%" > "%BUILD%\art_mod.log" 2>&1
if errorlevel 1 (
    echo Failed to remap mod classes, see %BUILD%\art_mod.log
    exit /b 1
)

echo [4/5] Packing release jar...
pushd "%BUILD%\out"
jar xf "%BUILD%\classes-srg.jar"
if exist "META-INF\MANIFEST.MF" del /q "META-INF\MANIFEST.MF"
popd
xcopy /E /I /Y "%PROJ%src\main\resources" "%BUILD%\out" >nul
if errorlevel 1 (
    echo Cannot copy resources
    exit /b 1
)
if exist "%DIST%\%JARNAME%" del /q "%DIST%\%JARNAME%"
jar cf "%DIST%\%JARNAME%" -C "%BUILD%\out" .
if errorlevel 1 (
    echo Cannot build jar
    exit /b 1
)

echo [5/5] Done:
for %%F in ("%DIST%\%JARNAME%") do echo Built %%~fF ^(%%~zF bytes^)
endlocal
