package com.haval.h6dash;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Installs an APK through the head unit's own debug connection (adbd on 127.0.0.1:5555), the way a laptop
 * does it (driver, 2026-12-20). GWM's install whitelist stops installs that apps start, but not installs from
 * the shell, so the Updates button goes this way. Works while wireless debugging is on and adbd doesn't ask
 * for a key (ro.adb.secure unset on this unit); otherwise it says so and the update stays on the laptop.
 *
 * A minimal client of the adb wire protocol: CNXN, then OPEN "exec:cmd package install -S n", the APK as
 * WRTE packets (each acknowledged with OKAY), then the command's answer until CLSE.
 */
final class LocalAdb {
    private LocalAdb() {}

    static final int PORT = 5555;
    private static final int A_CNXN = 0x4e584e43, A_OPEN = 0x4e45504f, A_OKAY = 0x59414b4f,
            A_CLSE = 0x45534c43, A_WRTE = 0x45545257, A_AUTH = 0x48545541;
    private static final int VERSION = 0x01000000, MAX_DATA = 256 * 1024;

    /** Installs f; returns null on success, otherwise why not. */
    static String install(File f) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", PORT), 3000);
            s.setSoTimeout(120000);
            OutputStream out = s.getOutputStream();
            DataInputStream in = new DataInputStream(s.getInputStream());
            send(out, A_CNXN, VERSION, MAX_DATA, "host::\0".getBytes("UTF-8"));
            Msg m = read(in);
            if (m.cmd == A_AUTH) return "the head unit's debug connection wants a key";
            if (m.cmd != A_CNXN) return "unexpected answer from the debug connection";
            int max = Math.max(4096, Math.min(MAX_DATA, m.arg1));
            int local = 1;
            send(out, A_OPEN, local, 0, ("exec:cmd package install -r -S " + f.length() + "\0").getBytes("UTF-8"));
            m = read(in);
            if (m.cmd != A_OKAY) return "the debug connection refused the install";
            int remote = m.arg0;
            byte[] buf = new byte[max];
            try (InputStream fin = new FileInputStream(f)) {
                int n;
                while ((n = fin.read(buf)) > 0) {
                    byte[] chunk = n == buf.length ? buf : java.util.Arrays.copyOf(buf, n);
                    send(out, A_WRTE, local, remote, chunk);
                    // wait for this packet's OKAY; pass on anything the command says meanwhile
                    while (true) {
                        m = read(in);
                        if (m.cmd == A_OKAY) break;
                        if (m.cmd == A_WRTE) { send(out, A_OKAY, local, remote, null); continue; }
                        if (m.cmd == A_CLSE) return "the install stopped early";
                    }
                }
            }
            // the package manager's answer: "Success" or "Failure [...]"
            StringBuilder said = new StringBuilder();
            while (true) {
                m = read(in);
                if (m.cmd == A_WRTE) { said.append(new String(m.data, "UTF-8")); send(out, A_OKAY, local, remote, null); }
                else if (m.cmd == A_CLSE) break;
            }
            String r = said.toString().trim();
            L.i("update: local adb said " + r);
            return r.contains("Success") ? null : (r.isEmpty() ? "no answer from the package manager" : r);
        } catch (java.net.ConnectException e) {
            return "wireless debugging is off on the head unit";
        } catch (IOException e) {
            // our own package was replaced: Android stops this process before the answer arrives
            return "connection closed (" + e.getMessage() + ")";
        }
    }

    private static final class Msg { int cmd, arg0, arg1; byte[] data; }

    private static void send(OutputStream out, int cmd, int a0, int a1, byte[] data) throws IOException {
        int len = data == null ? 0 : data.length, sum = 0;
        for (int i = 0; i < len; i++) sum += data[i] & 0xFF;
        ByteBuffer b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(len).putInt(sum).putInt(cmd ^ 0xFFFFFFFF);
        out.write(b.array());
        if (len > 0) out.write(data);
        out.flush();
    }

    private static Msg read(DataInputStream in) throws IOException {
        byte[] h = new byte[24];
        in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = b.getInt(); m.arg0 = b.getInt(); m.arg1 = b.getInt();
        int len = b.getInt();
        if (len < 0 || len > 1 << 20) throw new IOException("bad packet");
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }
}
