package online.novacraft.novashare;

import java.io.*;
import java.security.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

final class Link {
  volatile DataInputStream in;
  volatile DataOutputStream out;
  final SecretKeySpec key;
  final int tx, rx;
  volatile long sent, read, chunks;
  final java.util.concurrent.ExecutorService responses =
      java.util.concurrent.Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "NovaShare ACK");
            t.setDaemon(true);
            return t;
          });
  final java.util.concurrent.atomic.AtomicBoolean scheduled =
      new java.util.concurrent.atomic.AtomicBoolean();

  void acknowledge() {
    if (!scheduled.compareAndSet(false, true)) return;
    responses.execute(
        () -> {
          try {
            synchronized (wire) {
              scheduled.set(false);
              if (!broken && !closed)
                frame(0, java.nio.ByteBuffer.allocate(8).putLong(read).array());
            }
          } catch (Exception e) {
            disconnect.run();
          }
        });
  }

  final String code;

  static byte[] hash(byte[]... items) throws Exception {
    MessageDigest d = MessageDigest.getInstance("SHA-256");
    for (byte[] b : items) d.update(b);
    return d.digest();
  }

  Link(InputStream i, OutputStream o, boolean host) throws Exception {
    in = new DataInputStream(new BufferedInputStream(i, 65536));
    out = new DataOutputStream(new BufferedOutputStream(o, 65536));
    tx = host ? 1 : 2;
    rx = 3 - tx;
    KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
    g.initialize(new ECGenParameterSpec("secp256r1"));
    KeyPair pair = g.generateKeyPair();
    byte[] mine = pair.getPublic().getEncoded();
    byte[] nonce = new byte[32];
    new SecureRandom().nextBytes(nonce);
    out.write(hash(mine, nonce));
    out.flush();
    byte[] commit = new byte[32];
    in.readFully(commit);
    out.writeShort(mine.length);
    out.write(mine);
    out.write(nonce);
    out.flush();
    int n = in.readUnsignedShort();
    if (n > 256) throw new IOException();
    byte[] peer = new byte[n], other = new byte[32];
    in.readFully(peer);
    in.readFully(other);
    if (!MessageDigest.isEqual(commit, hash(peer, other))) throw new IOException();
    KeyAgreement ka = KeyAgreement.getInstance("ECDH");
    ka.init(pair.getPrivate());
    ka.doPhase(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(peer)), true);
    byte[] secret =
        hash(
            ka.generateSecret(),
            host ? mine : peer,
            host ? peer : mine,
            host ? nonce : other,
            host ? other : nonce);
    key = new SecretKeySpec(hash(secret, new byte[] {1}), "AES");
    int num = java.nio.ByteBuffer.wrap(hash(secret, new byte[] {2})).getInt() & 0x7fffffff;
    code = String.format(Locale.US, "%06d", num % 1000000);
  }

  Cipher cipher(int mode, int dir, long seq) throws Exception {
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(
        mode,
        key,
        new GCMParameterSpec(
            128, java.nio.ByteBuffer.allocate(12).putInt(dir).putLong(seq).array()));
    return c;
  }

  // Cache unacknowledged ciphertext so a short outage never requires rewinding a content URI.
  final TreeMap<Long, byte[]> pending = new TreeMap<>();
  volatile boolean broken, closed;
  volatile long activity = System.nanoTime();
  Runnable disconnect = () -> {};
  final Object wire = new Object();

  synchronized void close() {
    closed = true;
    responses.shutdownNow();
    notifyAll();
  }

  synchronized void halt() {
    broken = true;
    notifyAll();
  }

  void send(int t, byte[] data) throws Exception {
    while (true) {
      synchronized (this) {
        while (!closed && (broken || pending.size() >= 24)) wait();
        if (closed) throw new EOFException();
      }
      synchronized (wire) {
        if (!broken) {
          frame(t, data);
          return;
        }
      }
    }
  }

  private void frame(int t, byte[] data) throws Exception {
    byte[] p = new byte[data.length + 1];
    p[0] = (byte) t;
    System.arraycopy(data, 0, p, 1, data.length);
    byte[] b = cipher(1, tx, sent).doFinal(p);
    synchronized (this) {
      pending.put(sent++, b);
    }
    try {
      emit(out, b);
    } catch (IOException e) {
      halt();
      disconnect.run();
    }
  }

  static void emit(DataOutputStream stream, byte[] b) throws IOException {
    stream.writeInt(b.length);
    stream.write(b);
    stream.flush();
  }

  byte[] get() throws Exception {
    while (true) {
      int n = in.readInt();
      if (n < 17 || n > 262161) throw new IOException();
      byte[] b = new byte[n];
      in.readFully(b);
      byte[] p = cipher(2, rx, read).doFinal(b);
      read++;
      activity = System.nanoTime();
      if (p[0] == 0) {
        if (p.length != 9) throw new IOException();
        long ack = java.nio.ByteBuffer.wrap(p, 1, 8).getLong();
        synchronized (this) {
          if (ack > sent || ack < 0) throw new IOException();
          pending.headMap(ack).clear();
          notifyAll();
        }
        continue;
      }
      if (p[0] != 6 || ++chunks % 4 == 0) {
        acknowledge();
      }
      return p;
    }
  }

  byte[] proof(int role, byte[] local, byte[] remote, long offset) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(hash(key.getEncoded(), new byte[] {3}), "HmacSHA256"));
    mac.update((byte) role);
    mac.update(local);
    mac.update(remote);
    return mac.doFinal(java.nio.ByteBuffer.allocate(8).putLong(offset).array());
  }

  void resume(InputStream input, OutputStream output) throws Exception {
    DataInputStream source = new DataInputStream(new BufferedInputStream(input, 65536));
    DataOutputStream target = new DataOutputStream(new BufferedOutputStream(output, 65536));
    byte[] mine = new byte[32], peer = new byte[32], tag = new byte[32];
    new SecureRandom().nextBytes(mine);
    target.write(mine);
    target.flush();
    source.readFully(peer);
    target.writeLong(read);
    target.write(proof(tx, mine, peer, read));
    target.flush();
    long offset = source.readLong();
    source.readFully(tag);
    if (!MessageDigest.isEqual(tag, proof(rx, peer, mine, offset))) throw new IOException();
    final List<byte[]> replay;
    synchronized (this) {
      if (offset > sent || offset < sent - pending.size() || closed) throw new IOException();
      pending.headMap(offset).clear();
      replay = new ArrayList<>(pending.values());
      in = source;
      out = target;
      activity = System.nanoTime();
    }
    new Thread(
            () -> {
              try {
                for (byte[] b : replay) emit(target, b);
                synchronized (this) {
                  if (out == target) {
                    broken = false;
                    notifyAll();
                  }
                }
              } catch (IOException e) {
                if (out == target) disconnect.run();
              }
            })
        .start();
  }
}
