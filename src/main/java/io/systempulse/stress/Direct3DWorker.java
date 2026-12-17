package io.systempulse.stress;

import io.systempulse.hardware.WinKernels;

/** The parent monitors this child and can terminate it if the driver stalls. */
public final class Direct3DWorker {
  private Direct3DWorker() {}

  public static void main(String[] args) throws Exception {
    if (System.in.read() != 1) return;
    var api = WinKernels.API;
    if (api == null) return;
    var gpu = api.openGpu();
    if (gpu == null) return;
    try {
      do {
        if (api.checkGpu(gpu) != 1) {
          System.out.write(2);
          System.out.flush();
          return;
        }
        System.out.write(1);
        System.out.flush();
      } while (System.in.read() == 1);
    } finally {
      api.closeGpu(gpu);
    }
  }
}
