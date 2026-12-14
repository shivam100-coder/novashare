package online.novacraft.novashare;

import static java.nio.charset.StandardCharsets.UTF_8;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.view.WindowManager;
import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodChannel;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends FlutterActivity {
  MethodChannel channel;
  volatile Session current;
  final Handler main = new Handler(Looper.getMainLooper());
  final UUID id = UUID.fromString("b952da4e-0ab2-48d4-a59d-c0ec67028a13");
  BluetoothAdapter bt;

  void event(String type, Object value) {
    channel.invokeMethod(type, value);
  }

  void stop(String why) {
    stopService(new Intent(this, TransferService.class));
    Session s = current;
    current = null;
    if (s != null) s.close();
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    event("closed", why);
  }

  public void onDestroy() {
    if (current != null) stop("");
    super.onDestroy();
  }

  void bluetooth() {
    try {
      bt = getSystemService(BluetoothManager.class).getAdapter();
      if (bt == null || !bt.isEnabled()) {
        event("error", "Turn on Bluetooth in Settings first.");
        return;
      }
      Map<String, String> names = new HashMap<>();
      for (BluetoothDevice d : bt.getBondedDevices())
        names.put(d.getAddress(), String.valueOf(d.getName()));
      event("devices", names);
    } catch (Exception e) {
      event("error", "Bluetooth unavailable. Check Nearby devices permission.");
    }
  }

  public void onRequestPermissionsResult(int request, String[] perms, int[] results) {
    super.onRequestPermissionsResult(request, perms, results);
    if (request == 94) {
      for (int r : results)
        if (r == 0) {
          recent();
          return;
        }
      browse();
      return;
    }
    if (request == 92) {
      if (results.length > 0 && results[0] == 0) scan();
      else event("error", "Camera permission denied. Use manual IP instead.");
    }
    if (request == 91) {
      if (results.length > 0 && results[0] == 0) bluetooth();
      else event("error", "Bluetooth permission denied. Wi-Fi still works.");
    }
  }

  void scan() {
    startActivityForResult(new Intent(this, ScanActivity.class), 56);
  }

  public void configureFlutterEngine(FlutterEngine engine) {
    super.configureFlutterEngine(engine);
    channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), "nova");
    channel.setMethodCallHandler(
        (call, result) -> {
          try {
            String arg = String.valueOf(call.arguments);
            Session s = current;
            switch (call.method) {
              case "scan":
                if (checkSelfPermission("android.permission.CAMERA") != 0)
                  requestPermissions(new String[] {"android.permission.CAMERA"}, 92);
                else scan();
                break;
              case "bt":
                if (Build.VERSION.SDK_INT >= 31
                    && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != 0)
                  requestPermissions(new String[] {"android.permission.BLUETOOTH_CONNECT"}, 91);
                else bluetooth();
                break;
              case "settings":
                startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                break;
              case "wifi":
              case "radio":
                if (s != null) stop("");
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                Session next = new Session();
                current = next;
                next.work(() -> next.start(call.method.equals("radio"), arg));
                break;
              case "stop":
                if (s != null && s.ready && !s.restoring) {
                  s.write(10, "");
                  main.postDelayed(
                      () -> {
                        if (current == s) stop("");
                      },
                      180);
                } else stop("");
                break;
              case "yes":
                if (s != null) {
                  startForegroundService(new Intent(this, TransferService.class));
                  s.write(1, "");
                  if (Build.VERSION.SDK_INT >= 33
                      && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0)
                    requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 93);
                }
                break;
              case "chat":
                if (s != null && s.ready) s.write(2, arg);
                break;
              case "pick":
                select(arg);
                break;
              case "remove":
                staged.remove(new ArrayList<>(staged.keySet()).get(Integer.parseInt(arg)));
                refresh();
                break;
              case "clear":
                staged.clear();
                refresh();
                break;
              case "sendSelected":
                if (s != null && s.ready && !staged.isEmpty()) {
                  s.queue.addAll(staged.keySet());
                  staged.clear();
                  refresh();
                  s.work(s::offer);
                }
                break;
              case "accept":
              case "reject":
                if (s != null) s.answer(call.method.equals("accept"));
                break;
              case "downloads":
                startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
                break;
            }
          } catch (Exception e) {
            event("error", "Action unavailable on this phone.");
          }
          result.success(null);
        });
  }

  final LinkedHashMap<Uri, String> staged = new LinkedHashMap<>();
  String category;

  void refresh() {
    event("selection", new ArrayList<>(staged.values()));
  }

  void browse() {
    try {
      String mime = "*/*";
      switch (category) {
        case "Photos":
          mime = "image/*";
          break;
        case "Videos":
          mime = "video/*";
          break;
        case "Audio":
          mime = "audio/*";
          break;
        case "PDF":
          mime = "application/pdf";
          break;
      }
      Intent i =
          new Intent(Intent.ACTION_OPEN_DOCUMENT)
              .addCategory(Intent.CATEGORY_OPENABLE)
              .setType(mime)
              .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
      if ("Documents".equals(category))
        i.putExtra(
            Intent.EXTRA_MIME_TYPES,
            new String[] {
              "application/pdf",
              "text/*",
              "application/msword",
              "application/vnd.ms-excel",
              "application/vnd.ms-powerpoint",
              "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
              "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
              "application/vnd.openxmlformats-officedocument.presentationml.presentation",
              "application/rtf",
              "application/vnd.oasis.opendocument.text"
            });
      startActivityForResult(i, 55);
    } catch (Exception e) {
      event("error", "Enable Android Files to browse documents.");
    }
  }

  void select(String kind) {
    category = kind;
    String permission;
    switch (kind) {
      case "Photos":
        permission = "android.permission.READ_MEDIA_IMAGES";
        break;
      case "Videos":
        permission = "android.permission.READ_MEDIA_VIDEO";
        break;
      case "Audio":
        permission = "android.permission.READ_MEDIA_AUDIO";
        break;
      default:
        browse();
        return;
    }
    if (Build.VERSION.SDK_INT < 33) permission = "android.permission.READ_EXTERNAL_STORAGE";
    if (checkSelfPermission(permission) == 0) {
      recent();
      return;
    }
    if (Build.VERSION.SDK_INT >= 34 && !kind.equals("Audio"))
      requestPermissions(
          new String[] {permission, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"}, 94);
    else requestPermissions(new String[] {permission}, 94);
  }

  void recent() {
    final String kind = category;
    if (kind == null) return;
    Uri root =
        kind.equals("Audio")
            ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            : kind.equals("Photos")
                ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
    new Thread(
            () -> {
              ArrayList<String> names = new ArrayList<>();
              ArrayList<Uri> uris = new ArrayList<>();
              try (Cursor c =
                  getContentResolver()
                      .query(
                          root,
                          new String[] {"_id", "_display_name"},
                          null,
                          null,
                          "date_added DESC")) {
                while (c != null && names.size() < 120 && c.moveToNext()) {
                  names.add(c.isNull(1) ? kind : c.getString(1));
                  uris.add(ContentUris.withAppendedId(root, c.getLong(0)));
                }
              } catch (Exception e) {
                names.clear();
              }
              runOnUiThread(
                  () -> {
                    if (isFinishing() || isDestroyed() || !kind.equals(category)) return;
                    if (names.isEmpty()) {
                      browse();
                      return;
                    }
                    boolean[] checked = new boolean[names.size()];
                    new AlertDialog.Builder(this)
                        .setTitle("Recent " + kind)
                        .setMultiChoiceItems(
                            names.toArray(new String[0]), checked, (d, n, v) -> checked[n] = v)
                        .setPositiveButton(
                            "Add",
                            (d, n) -> {
                              for (int j = 0; j < checked.length; j++)
                                if (checked[j]) staged.put(uris.get(j), names.get(j));
                              refresh();
                            })
                        .setNeutralButton("Browse all", (d, n) -> browse())
                        .setNegativeButton("Cancel", null)
                        .show();
                  });
            })
        .start();
  }

  protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req == 56 && res == RESULT_OK && data != null) {
      event("scanned", data.getStringExtra("ip"));
      return;
    }
    if (req != 55 || res != RESULT_OK || data == null) return;
    ArrayList<Uri> chosen = new ArrayList<>();
    ClipData clip = data.getClipData();
    if (clip == null) chosen.add(data.getData());
    else for (int i = 0; i < clip.getItemCount(); i++) chosen.add(clip.getItemAt(i).getUri());
    new Thread(
            () -> {
              LinkedHashMap<Uri, String> items = new LinkedHashMap<>();
              for (Uri u : chosen) {
                if (u == null || !"content".equals(u.getScheme())) continue;
                try (Cursor c =
                    getContentResolver()
                        .query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                  items.put(
                      u, c != null && c.moveToFirst() && !c.isNull(0) ? c.getString(0) : "File");
                } catch (Exception ignored) {
                }
              }
              runOnUiThread(
                  () -> {
                    if (isDestroyed()) return;
                    staged.putAll(items);
                    refresh();
                    if (items.isEmpty()) event("error", "Could not open selection. Try All files.");
                  });
            })
        .start();
  }

  interface Task {
    void run() throws Exception;
  }

  class Session {
    final List<Closeable> sockets = new CopyOnWriteArrayList<>();
    final ExecutorService writer = Executors.newSingleThreadExecutor();
    final Queue<Uri> queue = new ConcurrentLinkedQueue<>();
    final ContentResolver resolver = getContentResolver();
    volatile Link link;
    volatile boolean ready, dead, approved, confirmed;
    volatile String incoming, outgoing;
    volatile long expected, size;
    volatile Uri dest;
    OutputStream sink;
    MessageDigest digest;
    long received, lastRx, lastTx;

    void post(String k, Object v) {
      main.post(
          () -> {
            if (current == this) event(k, v);
          });
    }

    void fail(String msg) {
      main.post(
          () -> {
            if (current == this) stop(msg);
          });
    }

    void work(Task t) {
      new Thread(
              () -> {
                try {
                  t.run();
                } catch (Exception ex) {
                  fail("Connection interrupted. Check both phones, file access and free space.");
                }
              })
          .start();
    }

    void track(Closeable c) throws Exception {
      sockets.add(c);
      if (dead) {
        c.close();
        throw new IOException();
      }
    }

    void close() {
      dead = true;
      if (link != null) link.close();
      writer.shutdownNow();
      new Thread(
              () -> {
                for (Closeable c : sockets)
                  try {
                    c.close();
                  } catch (Exception ignored) {
                  }
                synchronized (this) {
                  try {
                    if (sink != null) sink.close();
                  } catch (Exception ignored) {
                  }
                  try {
                    if (dest != null) resolver.delete(dest, null, null);
                  } catch (Exception ignored) {
                  }
                }
              })
          .start();
    }

    void drop() {
      for (Closeable c : sockets)
        try {
          c.close();
        } catch (Exception ignored) {
        }
    }

    volatile boolean restoring;

    void connect(boolean radio, String address) throws Exception {
      boolean host = address.isEmpty();
      InputStream input;
      OutputStream output;
      if (radio) {
        BluetoothSocket b;
        if (host) {
          BluetoothServerSocket server = bt.listenUsingRfcommWithServiceRecord("NovaShare", id);
          track(server);
          if (!restoring) post("address", "Bluetooth");
          b = server.accept(restoring ? 9000 : 180000);
          server.close();
          track(b);
        } else {
          b = bt.getRemoteDevice(address).createRfcommSocketToServiceRecord(id);
          track(b);
          b.connect();
        }
        input = b.getInputStream();
        output = b.getOutputStream();
      } else {
        Socket sock;
        if (host) {
          ServerSocket server = new ServerSocket();
          track(server);
          server.setReuseAddress(true);
          server.bind(new InetSocketAddress(43927));
          List<String> ips = new ArrayList<>();
          for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces()))
            for (InetAddress a : Collections.list(net.getInetAddresses()))
              if (a instanceof Inet4Address && a.isSiteLocalAddress()) ips.add(a.getHostAddress());
          if (ips.isEmpty()) {
            if (restoring) throw new IOException();
            fail("Connect to Wi-Fi or switch on a hotspot first.");
            return;
          }
          if (!restoring) {
            post("address", String.join("\n", ips));
            for (String ip : ips) post("qr", Arrays.asList(ip, ScanActivity.render(ip)));
          }
          server.setSoTimeout(restoring ? 9000 : 180000);
          sock = server.accept();
          track(sock);
          server.close();
        } else {
          InetAddress addr = InetAddress.getByName(address);
          if (!addr.isSiteLocalAddress()) throw new IOException();
          sock = new Socket();
          track(sock);
          sock.connect(new InetSocketAddress(addr, 43927), 10000);
        }
        sock.setSoTimeout(20000);
        sock.setTcpNoDelay(true);
        input = sock.getInputStream();
        output = sock.getOutputStream();
      }
      if (restoring) {
        final Closeable active = sockets.get(sockets.size() - 1);
        main.postDelayed(
            () -> {
              if (restoring && sockets.contains(active))
                try {
                  active.close();
                } catch (Exception ignored) {
                }
            },
            12000);
        link.resume(input, output);
        return;
      }
      main.postDelayed(
          () -> {
            if (current == this && !ready) stop("Pairing timed out.");
          },
          90000);
      link = new Link(input, output, host);
      post("verify", link.code);
      link.disconnect = this::drop;
    }

    void start(boolean radio, String address) throws Exception {
      connect(radio, address);
      work(
          () -> {
            while (!dead) {
              Thread.sleep(5000);
              if (!restoring && !dead) {
                if (System.nanoTime() - link.activity > 25000000000L) drop();
                else if (!link.broken) write(9, "");
              }
            }
          });
      while (!dead) {
        byte[] b;
        try {
          b = link.get();
        } catch (IOException io) {
          if (dead || !ready) throw io;
          restoring = true;
          link.halt();
          post("retry", true);
          long end = SystemClock.elapsedRealtime() + 90000;
          while (!dead) {
            drop();
            sockets.clear();
            if (SystemClock.elapsedRealtime() > end) throw io;
            Thread.sleep(address.isEmpty() ? 400 : 1400);
            if (dead) return;
            try {
              connect(radio, address);
              break;
            } catch (IOException retry) {
            }
          }
          restoring = false;
          post("retry", false);
          continue;
        }
        int t = b[0];
        if (t == 9) continue;
        if (t == 10) {
          fail("Peer disconnected");
          return;
        }
        if (t == 1 && !confirmed) {
          confirmed = true;
          check();
          continue;
        }
        if (!ready) throw new IOException();
        if (t == 6) {
          chunk(b);
          continue;
        }
        if (b.length > 16385) throw new IOException();
        String msg = new String(b, 1, b.length - 1, UTF_8);
        switch (t) {
          case 2:
            if (msg.length() > 4000) throw new IOException();
            post("chat", msg);
            break;
          case 3:
            if (incoming != null || msg.length() > 512) throw new IOException();
            int split = msg.indexOf('\n');
            expected = Long.parseLong(msg.substring(0, split));
            if (expected < -1) throw new IOException();
            incoming = safe(msg.substring(split + 1));
            post("request", Arrays.asList(incoming, expected));
            break;
          case 4:
            if (outgoing == null || sending) throw new IOException();
            sending = true;
            work(this::stream);
            break;
          case 5:
            if (outgoing == null || sending) throw new IOException();
            finish("Declined · ");
            break;
          case 7:
            complete(b);
            break;
          case 8:
            if (!sending || !ended) throw new IOException();
            finish("Sent · ");
            break;
          default:
            throw new IOException();
        }
      }
    }

    synchronized void check() {
      if (confirmed && approved && !ready) {
        ready = true;
        post("ready", "");
      }
    }

    void write(int type, String value) {
      writer.execute(
          () -> {
            try {
              if (type == 1) {
                approved = true;
                check();
              }
              link.send(type, value.getBytes(UTF_8));
            } catch (Exception e) {
              fail("Disconnected");
            }
          });
    }

    String safe(String n) {
      String v = n.replaceAll("[^\\p{L}\\p{M}\\p{N} ._()+-]", "_").trim();
      return v.isEmpty() || v.startsWith(".") ? "Share" + v : v;
    }

    volatile boolean sending, ended;

    synchronized void offer() throws Exception {
      if (outgoing != null || queue.isEmpty()) return;
      size = -1;
      String name = "File";
      try (Cursor c =
          resolver.query(
              queue.peek(),
              new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
              null,
              null,
              null)) {
        if (c != null && c.moveToFirst()) {
          if (!c.isNull(0)) name = safe(c.getString(0));
          if (!c.isNull(1)) size = c.getLong(1);
        }
      }
      outgoing = name;
      post("offer", Arrays.asList(name, size, queue.size()));
      write(3, size + "\n" + name);
    }

    synchronized void finish(String prefix) throws Exception {
      post("sent", prefix + outgoing);
      queue.remove();
      outgoing = null;
      sending = false;
      ended = false;
      offer();
    }

    void stream() throws Exception {
      byte[] buf = new byte[262144];
      MessageDigest d = MessageDigest.getInstance("SHA-256");
      long total = 0;
      try (InputStream src = resolver.openInputStream(queue.element())) {
        int n;
        while ((n = src.read(buf)) != -1) {
          if (dead) return;
          d.update(buf, 0, n);
          link.send(6, n == buf.length ? buf : Arrays.copyOf(buf, n));
          total += n;
          long now = SystemClock.elapsedRealtime();
          if (now - lastTx > 250) {
            lastTx = now;
            post("tx", total);
          }
        }
      }
      if (size >= 0 && size != total) throw new IOException();
      ended = true;
      link.send(7, d.digest());
    }

    void answer(boolean yes) {
      work(
          () -> {
            synchronized (this) {
              if (dead || incoming == null || sink != null) return;
              if (!yes) {
                incoming = null;
                write(5, "");
                return;
              }
              if (expected > Environment.getExternalStorageDirectory().getUsableSpace()) {
                incoming = null;
                write(5, "");
                post("noSpace", "Insufficient storage");
                return;
              }
              ContentValues v = new ContentValues();
              v.put("_display_name", incoming);
              v.put("relative_path", "Download/NovaShare");
              v.put("is_pending", 1);
              dest = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
              sink = new BufferedOutputStream(resolver.openOutputStream(dest));
              received = 0;
              digest = MessageDigest.getInstance("SHA-256");
              write(4, "");
            }
          });
    }

    synchronized void chunk(byte[] data) throws Exception {
      if (data.length < 2) throw new IOException();
      received += data.length - 1;
      if (sink == null || dead || (expected >= 0 && received > expected)) throw new IOException();
      sink.write(data, 1, data.length - 1);
      digest.update(data, 1, data.length - 1);
      long now = SystemClock.elapsedRealtime();
      if (now - lastRx > 250) {
        lastRx = now;
        post("rx", received);
      }
    }

    synchronized void complete(byte[] data) throws Exception {
      if (dead
          || sink == null
          || (expected >= 0 && expected != received)
          || !MessageDigest.isEqual(digest.digest(), Arrays.copyOfRange(data, 1, data.length)))
        throw new IOException();
      sink.close();
      ContentValues v = new ContentValues();
      v.put("is_pending", 0);
      if (resolver.update(dest, v, null, null) != 1) throw new IOException();
      dest = null;
      sink = null;
      post("saved", incoming);
      incoming = null;
      write(8, "");
    }
  }
}
