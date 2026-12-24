package com.codm.optimizer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
public class ShellService extends IShellService.Stub {
    private String run(String... args) {
        try {
            Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[1024]; int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            int code = p.waitFor();
            return "exit=" + code + " " + new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (Exception e) { return "Error: " + e.getMessage(); }
    }
    public String getSize() { return run("/system/bin/wm", "size"); }
    public String setSize(int width, int height) {
        if (width < 400 || height < 400 || width > 5000 || height > 5000) return "Invalid size";
        return run("/system/bin/wm", "size", width + "x" + height);
    }
    public String resetSize() { return run("/system/bin/wm", "size", "reset"); }
    public void destroy() { android.os.Process.killProcess(android.os.Process.myPid()); }
}
