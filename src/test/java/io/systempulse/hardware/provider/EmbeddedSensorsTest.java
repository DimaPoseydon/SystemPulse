package io.systempulse.hardware.provider;

import static org.junit.jupiter.api.Assertions.*;

import io.systempulse.hardware.Frame;
import java.io.*;
import org.junit.jupiter.api.Test;

class EmbeddedSensorsTest {
  private static Frame parse(String s) throws Exception {
    Frame f = new Frame();
    EmbeddedSensors.read(f, new BufferedReader(new StringReader(s)));
    return f;
  }

  @Test
  void intelAmdAndGpuWithoutExternalWmi() throws Exception {
    var f =
        parse(
            "/intelcpu/0/temperature/1\tCPU Core #1\tTemperature\t62.25\r\n"
                + "/intelcpu/0/temperature/2\tCPU Package\tTemperature\t64.5\r\n"
                + "/intelcpu/0/temperature/3\tCPU Core #2 Distance to TjMax\tTemperature\t99\r\n"
                + "/gpu-nvidia/0/temperature/0\tGPU Core\tTemperature\t52\r\nEND\r\n");
    assertEquals(64.5, f.snapshot().value("cpu.temp"));
    assertEquals("SystemPulse", f.values.get("cpu.temp").source());
    assertEquals(52d, f.snapshot().value("gpu.temp"));
    assertFalse(f.values.containsKey("cpu.lhm./intelcpu/0/temperature/3"));
    assertEquals(
        70.25,
        parse("/amdcpu/0/temperature/2\tCore (Tctl/Tdie)\tTemperature\t70.25\nEND\n")
            .snapshot()
            .value("cpu.temp"));
  }

  @Test
  void ccdAndHybridCoresAreRecognisedButBoardAndHeadroomAreNot() throws Exception {
    assertEquals(
        58.5,
        parse("/amdcpu/0/temperature/1\tCCD #1\tTemperature\t58.5\nEND\n")
            .snapshot()
            .value("cpu.temp"));
    assertEquals(
        71.0,
        parse(
                "/intelcpu/0/temperature/1\tCPU P-Core #2\tTemperature\t71\n"
                    + "/intelcpu/0/temperature/2\tCPU E-Core #4\tTemperature\t63\n"
                    + "/intelcpu/0/temperature/3\tCPU E-Core #4 Distance to TjMax\tTemperature"
                    + "\t95\n"
                    + "/board/0/temperature/0\tCPU Package\tTemperature\t98\n"
                    + "END\n")
            .snapshot()
            .value("cpu.temp"));
  }

  @Test
  void unsupportedAndPartialFramesCannotFakeMeasurements() throws Exception {
    var f =
        parse(
            "/amdcpu/0/temperature/0\tCore (Tctl/Tdie)\tTemperature\t0\n"
                + "/intelcpu/0/temperature/2\tCPU Package\tTemperature\tNaN\n"
                + "/gpu-amd/0/temperature/0\tGPU Core\tTemperature\tN/A\nEND\n");
    assertNull(f.snapshot().value("cpu.temp"));
    assertNull(f.snapshot().value("gpu.temp"));
    var target = new Frame();
    assertThrows(
        IOException.class,
        () ->
            EmbeddedSensors.read(
                target,
                new BufferedReader(
                    new StringReader(
                        "/intelcpu/0/temperature/0\tCPU Package\tTemperature\t55\n"))));
    assertTrue(target.values.isEmpty());
  }
}
