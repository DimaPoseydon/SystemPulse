# Сборка Windows x64

## Инструменты

1. Windows 10 или 11 x64. Используйте полный JDK 21 x64, например Temurin или Zulu Community. В каталоге bin должны быть javac.exe, jlink.exe и jpackage.exe.
2. Установите JAVA_HOME на корень JDK, без суффикса bin. Запустите новую консоль. Из корня проекта выполните `"%JAVA_HOME%\bin\javac.exe" -version` в cmd.exe.
3. Для установщика используйте [WiX Toolset 3.14.1](https://github.com/wixtoolset/wix3/releases/tag/wix3141rtm). Добавьте папку bin в PATH. Проверьте `where candle.exe` и `where light.exe`. Наличие только wix.exe версии 4 или 5 не удовлетворяет этому скрипту. Версия 3 нужна на сборочной машине. При использовании устаревшей ветки WiX учитывайте правила безопасности своей организации.
4. Maven Wrapper включён в архив. Для первого разрешения зависимостей требуется HTTPS-доступ к Maven Central. Повторный запуск приложения работает без подключения к сети.

## Сценарии cmd.exe

| Команда | Результат |
|---|---|
| `build.bat` | Чистая сборка Maven, JUnit, target\\SystemPulse.jar и target\\lib |
| `package.bat image` | Предыдущие действия, jlink, jpackage и каталог target\\image\\SystemPulse |
| `package.bat` | Тот же каталог и target\\installer\\SystemPulse-Setup.exe |
| `mvnw.cmd -Dpulse.ui=true -Dpulse.soak=300 test` | Дополнительные GUI-проверки. Требуется доступный интерактивный рабочий стол |

В PowerShell запускайте локальные сценарии с префиксом .\\, например `.\\package.bat`. Перед повторной сборкой закройте запущенную копию из target, так как Maven очищает этот каталог. Для переноса используйте всю папку SystemPulse. Загрузчик обращается к app и runtime рядом с EXE. WiX не требуется на конечном компьютере.

Опции jpackage создают установку для текущего пользователя, ярлыки в меню «Пуск» и на рабочем столе. Удаление выполняется стандартно через «Параметры → Приложения». Если включили автозапуск, перед удалением выключите его в SystemPulse. Личная БД в AppData сохраняется отдельно. Скрипты не подписывают файлы. Для публичной публикации нужна проверка пакета на целевых системах и подписание доверенным сертификатом издателя.

В .github/workflows/windows.yml находится вручную запускаемая сборка Windows. Файл не публикует релизов. Для работы в GitHub Actions нужны доступные runner Windows, JDK и WiX. В этой среде workflow не запускался.

## Происхождение переносимого архива из Linux

Это подготовленная к проверке сборка с официальным GUI-загрузчиком Windows из jdk.jpackage.jmod. Системный jpackage генерирует установщики только для своей платформы. На Linux использовались кросс-сборка JavaFX и модули Windows JDK. Для такой подготовки нужен JDK 21 Linux, распакованный Windows x64 JDK 21 с jmods, Python 3.10+ и новый выходной каталог. Выполняйте в отдельной копии проекта.

```sh
./mvnw -Djavafx.platform=win -DskipTests clean package
jlink --module-path "$WIN_JDK/jmods" \
  --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.charsets,jdk.zipfs,jdk.management,jdk.accessibility,jdk.crypto.mscapi \
  --no-header-files --no-man-pages --compress=zip-6 --output dist/SystemPulse/runtime
python3 packaging/portable.py "$WIN_JDK/jmods/jdk.jpackage.jmod" dist/SystemPulse
npm install --prefix packaging --ignore-scripts --no-save resedit@3.1.1
node packaging/brand.mjs dist/SystemPulse/SystemPulse.exe packaging/SystemPulse.ico dist/SystemPulse/SystemPulse.exe
cp -r docs dist/SystemPulse/
```

Перенесите также лицензионные уведомления выбранного поставщика JDK. Проверяйте целевую архитектуру, зависимости и SHA-256 дистрибутива. В поставляемом архиве использован Zulu Community JDK 21.0.13.1 x64, исходная контрольная сумма `14e7a0395df4f09b508d50aa65a858650d59eb8d2221df57b4742d0830f3a3a0`. При кросс-сборке значок встраивается в ресурс EXE отдельным шагом с помощью Node.js и resedit. Для обычной сборки на Windows используется параметр jpackage --icon. На машине пользователя Node.js не нужен.

[Документация jpackage JDK 21](https://docs.oracle.com/en/java/javase/21/jpackage/packaging-overview.html) · [Код WindowsAppImageBuilder](https://github.com/openjdk/jdk21u/blob/master/src/jdk.jpackage/windows/classes/jdk/jpackage/internal/WindowsAppImageBuilder.java) · [Формат файла cfg](https://github.com/openjdk/jdk21u/blob/master/src/jdk.jpackage/share/classes/jdk/jpackage/internal/CfgFile.java)

## Встроенный модуль x64

Готовая библиотека находится в src/main/resources/win32-x86-64/PulseKernels.dll. Она автоматически попадает в JAR при сборке Maven. Для пересборки библиотеки нужен MinGW-w64 с GCC 14 и GNU Make. Выполните из корня проекта следующую команду.

```sh
make -B -C native CXX=x86_64-w64-mingw32-g++-posix
```

Команда компилирует kernels.cpp и devices.cpp. При изменении шейдера сначала в каталоге native пересоздайте shader.h компилятором из Microsoft Windows SDK.

```bat
fxc.exe /T cs_5_0 /E main /O3 /Fh shader.h /Vn pulseShader pulse.hlsl
```

Затем пересоберите DLL и JAR. Для запуска переносимой сборки компиляторы и Windows SDK не нужны.

## Модуль датчиков

Папка `packaging\sensors` копируется в `target\sensors` при сборке Maven и в `app\sensors` при упаковке. В ней находятся готовый модуль .NET Framework x64 и его зависимости. Сборка модуля отдельно от Java выполняется из корневой папки в cmd.exe.

```bat
"%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /target:winexe /platform:x64 /optimize+ /r:packaging\sensors\LibreHardwareMonitorLib.dll /out:packaging\sensors\SystemPulse.Sensors.exe packaging\Sensors.cs
```

Команда требует .NET Framework 4.7.2 или новее. Для повторной упаковки используйте `package.bat image`. Для обновления библиотеки заменяйте комплект DLL из одной официальной версии, проверяйте подписи, лицензии и совместимость. Файл в `driver` не запускается ни сборкой, ни приложением.
