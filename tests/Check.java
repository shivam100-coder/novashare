package online.novacraft.novashare;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.AEADBadTagException;

class Check {
  static ServerSocket srv;
  static Socket left, right;
  static Link x, y;

  static void pair(boolean resume) throws Exception {
    left = new Socket(InetAddress.getLoopbackAddress(), srv.getLocalPort());
    right = srv.accept();
    FutureTask<Void> task =
        new FutureTask<>(
            () -> {
              if (resume) y.resume(right.getInputStream(), right.getOutputStream());
              else y = new Link(right.getInputStream(), right.getOutputStream(), true);
              return null;
            });
    new Thread(task).start();
    if (resume) x.resume(left.getInputStream(), left.getOutputStream());
    else x = new Link(left.getInputStream(), left.getOutputStream(), false);
    task.get(3, TimeUnit.SECONDS);
    if (!x.code.equals(y.code)) throw new AssertionError();
  }

  static void check(int i, byte[] data) throws Exception {
    byte[] r = y.get();
    if (r[0] != 6 || r[1] != (byte) i || !Arrays.equals(data, 1, data.length, r, 2, r.length))
      throw new AssertionError();
  }

  public static void main(String[] args) throws Exception {
    srv = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    pair(false);
    byte[] data = new byte[262144];
    new Random(17).nextBytes(data);
    for (int i = 0; i < 6; i++) {
      data[0] = (byte) i;
      x.send(6, data);
      if (i < 5) check(i, data);
    }
    left.close();
    right.close();
    x.halt();
    y.halt();
    pair(true);
    check(5, data);
    FutureTask<byte[]> chat = new FutureTask<>(() -> x.get());
    new Thread(chat).start();
    for (int i = 6; i < 64; i++) {
      data[0] = (byte) i;
      x.send(6, data);
      check(i, data);
    }
    y.send(2, "नमस्ते".getBytes("UTF-8"));
    byte[] b = chat.get(5, TimeUnit.SECONDS);
    if (!new String(b, 1, b.length - 1, "UTF-8").equals("नमस्ते")) throw new AssertionError();
    x.out.writeInt(17);
    x.out.write(new byte[17]);
    x.out.flush();
    try {
      y.get();
      throw new AssertionError("Accepted forged frame");
    } catch (AEADBadTagException expected) {
    }
    left.close();
    right.close();
    srv.close();
    System.out.println(
        "PASS pairing, 16 MiB, forced drop and replay, ordered bytes, Hindi chat, rejected corrupt"
            + " tag");
  }
}
