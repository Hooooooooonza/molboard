@echo off
rem Starts MolBoard; builds it first when there is no build yet.
setlocal
set "dir=%~dp0"
if not exist "%dir%target\molboard.jar" (
    echo Building MolBoard, this takes a while...
    pushd "%dir%"
    call mvn -q -B package -DskipTests
    popd
)
if not exist "%dir%target\molboard.jar" (
    echo The build failed. It needs a JDK 21 or newer and Maven.
    pause
    exit /b 1
)
start "" javaw --enable-native-access=ALL-UNNAMED -Dmolboard.home="%dir%." -jar "%dir%target\molboard.jar" %*
