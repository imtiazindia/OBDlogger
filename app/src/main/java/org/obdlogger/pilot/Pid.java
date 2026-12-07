package org.obdlogger.pilot;

import java.util.Locale;

final class Pid {
  static String decode(int expected, int mode, int pid, int a, int b) {
    if (mode != 0x41 || expected != pid || a < 0 || a > 255 || b < 0 || b > 255)
      throw new IllegalArgumentException("Unexpected response");
    int raw = a * 256 + b;
    if (pid == 0x42) return String.format(Locale.ROOT, "%.3f", raw / 1000.0);
    if (pid == 0x0c) return String.format(Locale.ROOT, "%.2f", raw / 4.0);
    throw new IllegalArgumentException("Unsupported PID");
  }
}
