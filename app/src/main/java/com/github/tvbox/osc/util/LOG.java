package com.github.tvbox.osc.util;

import android.util.Log;

import com.github.tvbox.osc.base.App;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 应用运行日志。除了打到系统日志，还在应用私有目录保留最近 500 条，供设置页查看。
 * 会接住未捕获异常，并尽量把 printStackTrace 打到 System.err 的栈也收进来。
 */
public class LOG {
    private static final String TAG = "TVBox-runtime";
    private static final int MAX_LOG_LENGTH = 3000;
    /** 设置页里保留的条数。超出后丢掉最旧的。 */
    private static final int MAX_LINES = 500;
    /** 普通单条写入文件前的长度上限。 */
    private static final int MAX_LINE_CHARS = 2000;
    /** 异常栈允许更长，避免 NPE 栈被截掉只剩前几行。 */
    private static final int MAX_STACK_CHARS = 16000;
    private static final String FILE_NAME = "runtime.log";
    private static final Object LOCK = new Object();
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    /** 正在把 stderr 桥接到本日志，避免递归。 */
    private static final AtomicBoolean BRIDGING_ERR = new AtomicBoolean(false);
    private static boolean loaded;

    /**
     * 读出上次留下的日志，并接住未捕获异常。应在应用启动、其它日志写出之前调用。
     */
    public static void init() {
        synchronized (LOCK) {
            if (loaded) {
                return;
            }
            loaded = true;
            loadFromDisk();
        }
        installCrashHandler();
        installSystemErrBridge();
    }

    public static void e(String msg) {
        Log.e(TAG, "" + msg);
        record("E", msg, MAX_LINE_CHARS);
    }

    /**
     * 记录异常完整栈，供设置页排查。可在 catch 里替代 printStackTrace。
     *
     * @param error 异常，可为 null
     */
    public static void e(Throwable error) {
        e(null, error);
    }

    /**
     * 记录带说明的异常栈。
     *
     * @param msg   业务说明，可空
     * @param error 异常，可为 null
     */
    public static void e(String msg, Throwable error) {
        String text = formatThrowable(msg, error);
        Log.e(TAG, text);
        record("E", text, MAX_STACK_CHARS);
    }

    public static void i(String msg) {
        Log.i(TAG, "" + msg);
        record("I", msg, MAX_LINE_CHARS);
    }

    public static void longI(String prefix, String msg) {
        longLog(Log.INFO, prefix, msg);
        record("I", (prefix == null ? "" : prefix) + (msg == null ? "null" : msg), MAX_LINE_CHARS);
    }

    public static void longE(String prefix, String msg) {
        longLog(Log.ERROR, prefix, msg);
        record("E", (prefix == null ? "" : prefix) + (msg == null ? "null" : msg), MAX_LINE_CHARS);
    }

    /**
     * 设置页展示用的全文。没有日志时返回空串。
     */
    public static String getText() {
        synchronized (LOCK) {
            if (!loaded) {
                loaded = true;
                loadFromDisk();
            }
            if (LINES.isEmpty()) {
                return "";
            }
            StringBuilder builder = new StringBuilder();
            for (String line : LINES) {
                if (builder.length() > 0) {
                    builder.append('\n');
                }
                builder.append(line);
            }
            return builder.toString();
        }
    }

    /**
     * 清空内存和文件里的运行日志。
     */
    public static void clear() {
        synchronized (LOCK) {
            LINES.clear();
        }
        WRITER.execute(new Runnable() {
            @Override
            public void run() {
                writeSnapshot();
            }
        });
    }

    private static void record(String level, String msg, int maxChars) {
        String text = msg == null ? "null" : msg;
        if (text.length() > maxChars) {
            text = text.substring(0, maxChars) + "...";
        }
        // 文件按行存；栈里的换行改成可见分隔，避免一条栈拆成多条把 500 行配额吃光。
        text = text.replace("\r", " ").replace("\n", " | ");
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.CHINA).format(new Date())
                + " " + level + " " + text;
        synchronized (LOCK) {
            if (!loaded) {
                loaded = true;
                loadFromDisk();
            }
            LINES.addLast(line);
            while (LINES.size() > MAX_LINES) {
                LINES.removeFirst();
            }
        }
        WRITER.execute(new Runnable() {
            @Override
            public void run() {
                writeSnapshot();
            }
        });
    }

    /**
     * 崩溃时在当前线程把日志落盘，避免进程退出前后台写线程来不及执行。
     */
    private static void recordAndFlush(String level, String msg) {
        record(level, msg, MAX_STACK_CHARS);
        writeSnapshot();
    }

    /**
     * @param msg   说明，可空
     * @param error 异常，可空
     * @return 说明 + 栈文本
     */
    private static String formatThrowable(String msg, Throwable error) {
        StringWriter writer = new StringWriter();
        if (msg != null && msg.length() > 0) {
            writer.write(msg);
            writer.write('\n');
        }
        if (error != null) {
            error.printStackTrace(new PrintWriter(writer));
        } else if (msg == null || msg.length() == 0) {
            writer.write("null");
        }
        return writer.toString();
    }

    private static void installCrashHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable error) {
                String name = thread == null ? "" : thread.getName();
                recordAndFlush("E", formatThrowable("uncaught " + name, error));
                if (previous != null) {
                    previous.uncaughtException(thread, error);
                }
            }
        });
    }

    /**
     * 把 System.err 上的异常栈（含大量 catch 后 printStackTrace）抄进运行日志。
     * 仍保留原 stderr 输出，方便 adb logcat 对照。
     */
    private static void installSystemErrBridge() {
        final PrintStream original = System.err;
        final StringBuilder stack = new StringBuilder();
        final AtomicBoolean collecting = new AtomicBoolean(false);
        OutputStream sink = new OutputStream() {
            @Override
            public void write(int b) {
                original.write(b);
            }

            @Override
            public void write(byte[] buf, int off, int len) {
                original.write(buf, off, len);
            }

            @Override
            public void flush() {
                original.flush();
            }

            @Override
            public void close() {
                original.close();
            }
        };
        System.setErr(new PrintStream(sink, true) {
            @Override
            public void println(String x) {
                super.println(x);
                noteLine(x);
            }

            @Override
            public void println(Object x) {
                super.println(x);
                noteLine(String.valueOf(x));
            }

            private void noteLine(String line) {
                if (line == null || BRIDGING_ERR.get()) {
                    return;
                }
                String trimmed = line;
                boolean start = looksLikeThrowableHeader(trimmed);
                boolean frame = trimmed.startsWith("\tat ") || trimmed.startsWith("Caused by:")
                        || trimmed.startsWith("Suppressed:");
                if (start) {
                    if (collecting.get() && stack.length() > 0) {
                        flushStack();
                    }
                    collecting.set(true);
                    stack.setLength(0);
                    stack.append(trimmed);
                    return;
                }
                if (collecting.get()) {
                    if (frame) {
                        stack.append('\n').append(trimmed);
                        return;
                    }
                    flushStack();
                }
            }

            private void flushStack() {
                collecting.set(false);
                if (stack.length() == 0) {
                    return;
                }
                String text = stack.toString();
                stack.setLength(0);
                if (!BRIDGING_ERR.compareAndSet(false, true)) {
                    return;
                }
                try {
                    record("E", "stderr " + text, MAX_STACK_CHARS);
                } finally {
                    BRIDGING_ERR.set(false);
                }
            }
        });
    }

    /**
     * @param line stderr 一行
     * @return 是否像异常头（Exception/Error 等）
     */
    private static boolean looksLikeThrowableHeader(String line) {
        if (line == null || line.length() == 0) {
            return false;
        }
        if (line.startsWith("\tat ") || line.startsWith("Caused by:") || line.startsWith("Suppressed:")) {
            return false;
        }
        return line.contains("Exception") || line.contains("Error:") || line.contains("Error ");
    }

    private static void loadFromDisk() {
        File file = logFile();
        if (file == null || !file.isFile()) {
            return;
        }
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.length() == 0) {
                    continue;
                }
                LINES.addLast(line);
                while (LINES.size() > MAX_LINES) {
                    LINES.removeFirst();
                }
            }
        } catch (Throwable th) {
            Log.e(TAG, "echo-log-load: " + th.getMessage());
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void writeSnapshot() {
        String[] snapshot;
        synchronized (LOCK) {
            snapshot = LINES.toArray(new String[0]);
        }
        File file = logFile();
        if (file == null) {
            return;
        }
        FileOutputStream output = null;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                Log.e(TAG, "echo-log-mkdir: " + parent.getAbsolutePath());
                return;
            }
            output = new FileOutputStream(file, false);
            for (int i = 0; i < snapshot.length; i++) {
                if (i > 0) {
                    output.write('\n');
                }
                output.write(snapshot[i].getBytes("UTF-8"));
            }
            output.flush();
        } catch (Throwable th) {
            Log.e(TAG, "echo-log-write: " + th.getMessage());
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static File logFile() {
        App app = App.getInstance();
        if (app == null) {
            return null;
        }
        return new File(app.getFilesDir(), FILE_NAME);
    }

    private static void longLog(int priority, String prefix, String msg) {
        String text = msg == null ? "null" : msg;
        String title = prefix == null ? "" : prefix;
        int length = text.length();
        if (length <= MAX_LOG_LENGTH) {
            Log.println(priority, TAG, title + text);
            return;
        }
        int count = (length + MAX_LOG_LENGTH - 1) / MAX_LOG_LENGTH;
        for (int i = 0; i < count; i++) {
            int start = i * MAX_LOG_LENGTH;
            int end = Math.min(start + MAX_LOG_LENGTH, length);
            Log.println(priority, TAG, title + "[" + (i + 1) + "/" + count + "] " + text.substring(start, end));
        }
    }
}
