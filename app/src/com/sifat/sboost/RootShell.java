package com.sifat.sboost;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/**
 * Minimal root command runner.
 * Only fixed internal commands are ever passed here; the single variable
 * input (package names) is validated by SBoostConfig before use, and
 * config file content is transferred base64-encoded.
 */
public final class RootShell {

    public static final class Result {
        public final int exitCode;
        public final String output;
        Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
        public boolean ok() { return exitCode == 0; }
    }

    private RootShell() {}

    /** Run a command as root, capture stdout+stderr. Never throws. */
    public static Result run(String command, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true)
                    .start();
            StringBuilder sb = new StringBuilder();
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), "UTF-8"));
            // read on this thread; commands we run produce small output
            String line;
            long deadline = System.currentTimeMillis() + timeoutMs;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
                if (System.currentTimeMillis() > deadline) break;
            }
            if (!p.waitFor(Math.max(1, deadline - System.currentTimeMillis()),
                    TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return new Result(-1, sb.toString());
            }
            return new Result(p.exitValue(), sb.toString());
        } catch (Exception e) {
            return new Result(-1, "");
        } finally {
            if (p != null) p.destroy();
        }
    }

    public static Result run(String command) {
        return run(command, 15000);
    }

    public interface Callback {
        void onResult(Result r);
    }

    /** Async variant for UI code. Callback fires on a background thread. */
    public static void runAsync(final String command, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                cb.onResult(RootShell.run(command));
            }
        }, "sboost-root").start();
    }
}
