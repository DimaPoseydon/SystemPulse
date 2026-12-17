"""Assemble an unsigned portable app from an existing Windows JDK's launcher and jlink image.

This optional cross-build step does not modify executables or create an installer.
Build in a separate clean tree with ./mvnw -Djavafx.platform=win -DskipTests clean package.
Pass the Windows jdk.jpackage.jmod and a fresh destination containing only runtime/.
"""
from pathlib import Path
import sys
import zipfile
import shutil

project = Path(__file__).resolve().parents[1]
jar = project / "target/SystemPulse.jar"
lib = jar.parent / "lib"
jmod = Path(sys.argv[1])
root = Path(sys.argv[2])
assert (root / "runtime/bin/server/jvm.dll").is_file()
assert (root / "runtime/bin/jli.dll").is_file()
assert not list(lib.glob("*-linux.jar"))
assert len(list(lib.glob("javafx-*-win.jar"))) == 4
with zipfile.ZipFile(jar) as app:
    assert "io/systempulse/app/Launcher.class" in app.namelist()
    assert "-win.jar" in app.read("META-INF/MANIFEST.MF").decode().replace("\r\n ", "")
with zipfile.ZipFile(jmod) as archive:
    launcher = archive.read("classes/jdk/jpackage/internal/resources/jpackageapplauncherw.exe")
assert launcher.startswith(b"MZ")
(root / "SystemPulse.exe").write_bytes(launcher)
app = root / "app"
app.mkdir(exist_ok=True)
shutil.copytree(lib, app / "lib", dirs_exist_ok=True)
shutil.copy2(jar, app)
shutil.copytree(project / "packaging/sensors", app / "sensors", dirs_exist_ok=True)
shutil.copytree(project / "packaging/legal", root / "legal", dirs_exist_ok=True)
shutil.copy2(project / "packaging/README.md", root / "README.md")
shutil.copy2(project / "THIRD-PARTY.md", root)
shutil.copytree(project / "docs", root / "docs", dirs_exist_ok=True)
shutil.copy2(project / "packaging/SystemPulse.ico", root)
entries = [
    "[Application]",
    r"app.classpath=$APPDIR\SystemPulse.jar",
    "app.mainclass=io.systempulse.app.Launcher",
    *[r"app.classpath=$APPDIR\lib" + "\\" + file.name for file in sorted(lib.glob("*.jar"))],
    "",
    "[JavaOptions]",
    "java-options=-Djpackage.app-version=1.3.1",
    "java-options=-Dfile.encoding=UTF-8",
    "java-options=-Dprism.lcdtext=false",
    "java-options=-XX:MaxRAMPercentage=50",
]
(app / "SystemPulse.cfg").write_text("\n".join(entries)+"\n", encoding="utf-8", newline="\r\n")
