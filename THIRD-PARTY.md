# Сторонние компоненты

Версии прямых зависимостей зафиксированы в pom.xml. Сборка не требует регистрации. Источники и документация приведены для аудита и повторной сборки.

| Проект | Версия | Лицензия и источник |
|---|---|---|
| JDK для переносимого комплекта | Azul Zulu Community 21.0.13.1 x64 | [Azul OpenJDK](https://www.azul.com/downloads/), GPLv2 с Classpath Exception и условия дистрибутива в runtime/legal и runtime/DISCLAIMER |
| JavaFX | 21.0.13 | [OpenJFX](https://openjfx.io/openjfx-docs/), GPLv2 с Classpath Exception, [исходники](https://github.com/openjdk/jfx21u) |
| OSHI | 6.8.3 | [MIT](https://github.com/oshi/oshi/tree/oshi-parent-6.8.3), [официальный POM](https://repo.maven.apache.org/maven2/com/github/oshi/oshi-parent/6.8.3/oshi-parent-6.8.3.pom) |
| JNA / JNA Platform | 5.17.0 | [Apache 2.0 или LGPL](https://github.com/java-native-access/jna/tree/5.17.0) |
| SQLite JDBC | 3.50.3.0 | [Apache 2.0](https://github.com/xerial/sqlite-jdbc), SQLite public domain |
| SLF4J / Logback | 2.0.17 / 1.5.32 | [MIT](https://www.slf4j.org/license.html), [EPL 2.0 или LGPL](https://logback.qos.ch/license.html) |
| Apache PDFBox, FontBox, PDFBox IO | 3.0.6 | [Apache 2.0](https://pdfbox.apache.org/3.0/getting-started.html) |
| Apache Commons Logging | 1.3.5 | [Apache 2.0](https://commons.apache.org/proper/commons-logging/) |
| Gson и Error Prone Annotations | 2.13.2 и 2.41.0 | [Apache 2.0](https://github.com/google/gson) |
| DejaVu Sans | 2.37 | [Bitstream Vera и изменения DejaVu](https://dejavu-fonts.github.io/License.html), полный текст рядом со шрифтом |
| Apache Maven Wrapper / Maven | 3.3.4 / 3.9.9 | [Apache 2.0](https://maven.apache.org/wrapper/) |
| JUnit Jupiter | 5.13.4 | [EPL 2.0](https://junit.org/junit5/docs/5.13.4/user-guide/), только тесты |

Тексты уведомлений включены в packaging/legal исходного проекта и legal переносимой версии. Дополнительные лицензии поставляются внутри JAR и среды Java. Библиотеки не модифицировались. Перед распространением публичных сборок проверьте условия соответствующей версии JDK, нативных библиотек и возможность получения их исходников.


PulseKernels.dll собрана из исходников проекта компилятором MinGW-w64 GCC 14.2. Используются [MinGW-w64](https://www.mingw-w64.org/), стандартная библиотека GCC с [GCC Runtime Library Exception](https://www.gnu.org/licenses/gcc-exception-3.1.html) и системные API Windows Direct3D 11, DXGI, SetupAPI. В модуль встроен байт-код собственного шейдера, собранный fxc из Windows SDK. Компилятор Microsoft не распространяется.


## Датчики CPU и GPU

Неизменённые DLL получены из [официального выпуска LibreHardwareMonitor 0.9.6](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor/releases/tag/v0.9.6). SHA-256 исходного архива равна `086d9f1b5a99e643edc2cfaaac16051685b551e4c5ac0b32a57c58c0e529c001`. Исходный код вспомогательного процесса SystemPulse находится в `packaging/Sensors.cs`.

| Компонент | Условия и исходный код |
|---|---|
| LibreHardwareMonitorLib 0.9.6 | © LibreHardwareMonitor contributors. MPL 2.0, [исходники](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor/tree/v0.9.6), MPL-2.0.txt и LibreHardwareMonitor-NOTICES.txt |
| PawnIO.Modules 0.2.2 в составе библиотеки | © namazso and contributors. LGPL 2.1, [исходники](https://github.com/namazso/PawnIO.Modules/tree/0.2.2), текст лицензии в LibreHardwareMonitor-NOTICES.txt |
| BlackSharp.Core 1.0.7 | © Florian K. MPL 2.0, [исходники](https://github.com/Blacktempel/BlackSharp/tree/c70b735c6cec123ee8a046ac4a0bc6c606f52cf0) |
| DiskInfoToolkit 1.1.2 | © Florian K. MPL 2.0, [исходники](https://github.com/Blacktempel/DiskInfoToolkit/tree/25319eae5781e75bcf141e844ceab2afe94d40ea) |
| RAMSPDToolkit-NDD 1.4.2 | © Florian K. MPL 2.0, [исходники](https://github.com/Blacktempel/RAMSPDToolkit/tree/3b47b960e0830fef344624ad5e389675d5f0a1ce) |
| HidSharp 2.6.4 | Copyright 2010–2025 James Bellinger. [Условия](https://www.nuget.org/packages/HidSharp/2.6.4), копия в HidSharp.txt |
| System.Buffers, System.Memory, System.Numerics.Vectors, System.Runtime.CompilerServices.Unsafe | © Microsoft Corporation, .NET Foundation and contributors. MIT, Dotnet-MIT.txt, [исходники](https://github.com/dotnet/maintenance-packages) |

Тексты MPL, LGPL и уведомления правообладателей находятся в каталоге legal. Исходные тексты указанных компонентов доступны по ссылкам выше без регистрации. Для замены библиотеки при самостоятельной сборке используйте указания в docs/WINDOWS.md. Условия сторонних лицензий сохраняются.

Официальный установщик [PawnIO Setup 2.2.0](https://github.com/namazso/PawnIO.Setup/releases/tag/2.2.0) поставляется без изменений с разрешения, находящегося в самом установщике. © 2026 namazso. “This installer can be redistributed unmodified.” SHA-256 файла `PawnIO_setup.exe` равна `1f519a22e47187f70a1379a48ca604981c4fcf694f4e65b734aaa74a9fba3032`. [Проект и лицензия драйвера](https://github.com/namazso/PawnIO). Программа не устанавливает его автоматически.
