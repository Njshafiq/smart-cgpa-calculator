package com.smartcgpa.service.ocr;

import net.sourceforge.tess4j.ITessAPI;
import net.sourceforge.tess4j.TessAPI;
import net.sourceforge.tess4j.Tesseract;
import net.sourceforge.tess4j.TesseractException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;

/**
 * Production-hardened Tesseract OCR wrapper.
 *
 * Prevents JVM process crashes (SIGSEGV 0xb) by:
 * 1. Pre-flight verification of tessdata path and eng.traineddata existence before any native call.
 * 2. Process-isolated CLI execution (tesseract binary) so native segfaults terminate only
 *    a child process, never the Spring Boot JVM.
 * 3. Return code validation on native C API (TessBaseAPIInit3) to prevent recog_all_words
 *    null pointer dereferences when Tess4J in-process execution is used.
 */
public class SafeTesseract extends Tesseract {

    private static final Logger log = LoggerFactory.getLogger(SafeTesseract.class);

    private static final ExecutorService IO_POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "safe-tesseract-io");
        t.setDaemon(true);
        return t;
    });

    private static final java.util.concurrent.atomic.AtomicInteger TIMEOUT_COUNTER = new java.util.concurrent.atomic.AtomicInteger(0);

    public static int getGlobalTimeoutCount() {
        return TIMEOUT_COUNTER.get();
    }

    /** Default per-call OCR timeout. Orientation trials set a shorter one. */
    public static final long DEFAULT_OCR_TIMEOUT_MS = 15_000L;

    // Static caches: probing `tesseract --version` (up to 5 candidate paths)
    // and re-verifying the datapath on every instance added process spawns to
    // every parse request. The CLI location does not change at runtime, and a
    // successfully resolved datapath for a given preferred path is stable.
    // Failed datapath resolutions are NOT cached, so a path that appears
    // later (or a test's synthetic tessdata) is still picked up.
    private static volatile boolean cliProbed = false;
    private static volatile String cachedCliExecutable = null;
    private static final java.util.concurrent.ConcurrentHashMap<String, String> DATAPATH_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final String NULL_PREFERRED_KEY = "\0null-preferred";

    // Daemon pool for the native (JNA) fallback, which has no interruptible
    // timeout of its own. On timeout the native thread may linger until the
    // library returns, but the request thread is released.
    private static final ExecutorService NATIVE_POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "safe-tesseract-native");
        t.setDaemon(true);
        return t;
    });

    private volatile String resolvedDatapath;
    private volatile boolean available;
    private final String cliExecutable;
    private String language = "eng";
    private int pageSegMode = 3;
    private volatile long ocrTimeoutMs = DEFAULT_OCR_TIMEOUT_MS;
    private volatile boolean lastCallTimedOut = false;

    public SafeTesseract() {
        this(null);
    }

    public SafeTesseract(String preferredDatapath) {
        super();
        this.resolvedDatapath = resolveTessdataPath(preferredDatapath);
        this.available = (this.resolvedDatapath != null && hasLanguageData(this.resolvedDatapath, "eng"));
        this.cliExecutable = findTesseractCli();

        if (this.resolvedDatapath != null) {
            super.setDatapath(this.resolvedDatapath);
        }
        super.setLanguage("eng");

        if (this.available) {
            log.info("SafeTesseract initialized: available=true, datapath='{}', cli='{}'",
                    this.resolvedDatapath, this.cliExecutable != null ? this.cliExecutable : "none (native-only)");
        } else {
            log.warn("SafeTesseract OCR unavailable: eng.traineddata not found (datapath='{}', TESSDATA_PREFIX='{}'); "
                            + "OCR extraction will degrade to Gemini/manual review. The rest of the application is unaffected.",
                    this.resolvedDatapath, System.getenv("TESSDATA_PREFIX"));
        }
    }

    public static SafeTesseract create(String preferredDatapath) {
        return new SafeTesseract(preferredDatapath);
    }

    /**
     * Resolves the actual directory containing eng.traineddata across environment variables,
     * system properties, and standard Linux/Windows installation directories.
     */
    public static String resolveTessdataPath(String preferredPath) {
        String cacheKey = preferredPath == null ? NULL_PREFERRED_KEY : preferredPath;
        String cached = DATAPATH_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        String resolved = resolveTessdataPathUncached(preferredPath);
        if (resolved != null) {
            DATAPATH_CACHE.put(cacheKey, resolved);
        }
        return resolved;
    }

    private static String resolveTessdataPathUncached(String preferredPath) {
        // 1. Explicitly configured path (e.g. app.tesseract.datapath)
        if (preferredPath != null && !preferredPath.isBlank()) {
            String verified = verifyTessdataCandidate(preferredPath);
            if (verified != null) {
                return verified;
            }
            // If running on Linux and path is a Windows default ("C:/..."), allow fallback
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (!os.contains("linux") || !preferredPath.startsWith("C:")) {
                // Explicit path was specified but invalid/missing language data: do not fall back
                return null;
            }
        }

        // 2. TESSDATA_PREFIX environment variable
        String envPrefix = System.getenv("TESSDATA_PREFIX");
        if (envPrefix != null && !envPrefix.isBlank()) {
            String verified = verifyTessdataCandidate(envPrefix);
            if (verified != null) return verified;
        }

        // 3. System property app.tesseract.datapath
        String sysProp = System.getProperty("app.tesseract.datapath");
        if (sysProp != null && !sysProp.isBlank()) {
            String verified = verifyTessdataCandidate(sysProp);
            if (verified != null) return verified;
        }

        // 4. Standard Linux / Render container candidate locations
        String[] linuxCandidates = {
                "/usr/share/tesseract-ocr/4.00/tessdata",
                "/usr/share/tesseract-ocr/5/tessdata",
                "/usr/share/tessdata",
                "/usr/local/share/tessdata",
                "/usr/share/tesseract-ocr/4.00",
                "/usr/share/tesseract-ocr/5"
        };
        for (String candidate : linuxCandidates) {
            String verified = verifyTessdataCandidate(candidate);
            if (verified != null) return verified;
        }

        // 5. Standard Windows candidate locations
        String[] winCandidates = {
                "C:/Program Files/Tesseract-OCR/tessdata",
                "C:/Program Files/Tesseract-OCR",
                "C:/Program Files (x86)/Tesseract-OCR/tessdata",
                "C:/Program Files (x86)/Tesseract-OCR"
        };
        for (String candidate : winCandidates) {
            String verified = verifyTessdataCandidate(candidate);
            if (verified != null) return verified;
        }

        // 6. Current working directory tessdata fallback
        return verifyTessdataCandidate("./tessdata");
    }

    /**
     * Checks whether a directory (or its 'tessdata' child directory) exists and contains eng.traineddata.
     */
    public static String verifyTessdataCandidate(String pathStr) {
        if (pathStr == null || pathStr.isBlank()) {
            return null;
        }
        File candidate = new File(pathStr);
        if (candidate.isDirectory() && new File(candidate, "eng.traineddata").isFile()) {
            return candidate.getAbsolutePath();
        }
        File subTessdata = new File(candidate, "tessdata");
        if (subTessdata.isDirectory() && new File(subTessdata, "eng.traineddata").isFile()) {
            return subTessdata.getAbsolutePath();
        }
        return null;
    }

    /**
     * Checks if a specific language traineddata file exists in the specified directory.
     */
    public static boolean hasLanguageData(String datapath, String language) {
        if (datapath == null || datapath.isBlank()) {
            return false;
        }
        String lang = (language != null && !language.isBlank()) ? language : "eng";
        File langFile = new File(datapath, lang + ".traineddata");
        return langFile.isFile() && langFile.canRead();
    }

    /**
     * Finds a working tesseract CLI binary on PATH or standard filesystem paths.
     */
    public static String findTesseractCli() {
        if (cliProbed) {
            return cachedCliExecutable;
        }
        synchronized (SafeTesseract.class) {
            if (cliProbed) {
                return cachedCliExecutable;
            }
            String found = null;
            if (isExecutableWorking("tesseract")) {
                found = "tesseract";
            } else {
                String[] standardPaths = {
                        "/usr/bin/tesseract",
                        "/usr/local/bin/tesseract",
                        "C:\\Program Files\\Tesseract-OCR\\tesseract.exe",
                        "C:\\Program Files (x86)\\Tesseract-OCR\\tesseract.exe"
                };
                for (String p : standardPaths) {
                    if (isExecutableWorking(p)) {
                        found = p;
                        break;
                    }
                }
            }
            cachedCliExecutable = found;
            cliProbed = true;
            return found;
        }
    }

    private static boolean isExecutableWorking(String executable) {
        try {
            Process p = new ProcessBuilder(executable, "--version").start();
            boolean ok = p.waitFor(2, TimeUnit.SECONDS);
            return ok && p.exitValue() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean isAvailable() {
        return available;
    }

    public String getResolvedDatapath() {
        return resolvedDatapath;
    }

    public String getCliExecutable() {
        return cliExecutable;
    }

    /** Per-call OCR timeout in milliseconds (clamped to 250ms..60s). */
    public void setOcrTimeoutMs(long timeoutMs) {
        this.ocrTimeoutMs = Math.max(250L, Math.min(timeoutMs, 60_000L));
    }

    public long getOcrTimeoutMs() {
        return ocrTimeoutMs;
    }

    /** True if the most recent doOCR call hit its timeout and returned "". */
    public boolean isLastCallTimedOut() {
        return lastCallTimedOut;
    }

    @Override
    public void setLanguage(String language) {
        super.setLanguage(language);
        this.language = language;
    }

    public String getLanguage() {
        return language;
    }

    @Override
    public void setPageSegMode(int mode) {
        super.setPageSegMode(mode);
        this.pageSegMode = mode;
    }

    public int getPageSegMode() {
        return pageSegMode;
    }

    @Override
    public void setDatapath(String datapath) {
        super.setDatapath(datapath);
        this.resolvedDatapath = verifyTessdataCandidate(datapath);
        this.available = (this.resolvedDatapath != null && hasLanguageData(this.resolvedDatapath, "eng"));
    }

    @Override
    public String doOCR(BufferedImage bi) throws TesseractException {
        lastCallTimedOut = false;
        if (bi == null) return "";
        if (!available) {
            log.warn("SafeTesseract: OCR language data 'eng.traineddata' unavailable in datapath {}. Skipping native execution to prevent JVM crash.", resolvedDatapath);
            return "";
        }
        if (cliExecutable != null) {
            return doOcrViaCli(bi);
        }
        return doOcrViaNative(bi);
    }

    @Override
    public String doOCR(BufferedImage bi, Rectangle rect) throws TesseractException {
        if (bi == null) return "";
        if (rect != null) {
            int x = Math.max(0, rect.x);
            int y = Math.max(0, rect.y);
            int w = Math.min(rect.width, bi.getWidth() - x);
            int h = Math.min(rect.height, bi.getHeight() - y);
            if (w > 0 && h > 0) {
                bi = bi.getSubimage(x, y, w, h);
            }
        }
        return doOCR(bi);
    }

    @Override
    public String doOCR(File file) throws TesseractException {
        lastCallTimedOut = false;
        if (file == null || !file.exists()) return "";
        if (!available) {
            log.warn("SafeTesseract: OCR language data 'eng.traineddata' unavailable in datapath {}. Skipping native execution to prevent JVM crash.", resolvedDatapath);
            return "";
        }
        if (cliExecutable != null) {
            return doOcrViaCli(file);
        }
        return doOcrViaNative(file);
    }

    @Override
    public String doOCR(File file, Rectangle rect) throws TesseractException {
        if (file == null || !file.exists()) return "";
        try {
            BufferedImage bi = ImageIO.read(file);
            if (bi != null) {
                return doOCR(bi, rect);
            }
        } catch (Exception e) {
            log.warn("SafeTesseract: could not read image file for rectangle OCR: {}", e.getMessage());
        }
        return doOCR(file);
    }

    /**
     * Executes OCR out-of-process using the tesseract CLI binary.
     * Process isolation guarantees that any native SIGSEGV in libtesseract/leptonica
     * will only terminate the child process and NEVER crash the host JVM.
     */
    private String doOcrViaCli(BufferedImage bi) {
        File tempFile = null;
        try {
            tempFile = File.createTempFile("smartcgpa_ocr_", ".bmp");
            tempFile.deleteOnExit();
            ImageIO.write(bi, "bmp", tempFile);
            return doOcrViaCli(tempFile);
        } catch (IOException e) {
            log.warn("Failed to create temporary image for CLI OCR: {}", e.getMessage());
            return doOcrViaNative(bi);
        } finally {
            if (tempFile != null && tempFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
        }
    }

    private String doOcrViaCli(File file) {
        Process process = null;
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(cliExecutable);
            cmd.add(file.getAbsolutePath());
            cmd.add("stdout");
            if (resolvedDatapath != null) {
                cmd.add("--tessdata-dir");
                cmd.add(resolvedDatapath);
            }
            cmd.add("-l");
            cmd.add(getLanguage() != null && !getLanguage().isBlank() ? getLanguage() : "eng");
            int psm = getPageSegMode();
            cmd.add("--psm");
            cmd.add(String.valueOf(psm >= 0 ? psm : 3));
            // LSTM-only engine: faster and avoids legacy-engine stalls.
            cmd.add("--oem");
            cmd.add("1");

            ProcessBuilder pb = new ProcessBuilder(cmd);
            // Tesseract's OpenMP threading thrashes on small (512MB/1CPU)
            // instances and can make a single page take tens of seconds.
            pb.environment().put("OMP_THREAD_LIMIT", "1");
            if (resolvedDatapath != null) {
                pb.environment().put("TESSDATA_PREFIX", resolvedDatapath);
            }
            pb.redirectErrorStream(false);
            process = pb.start();
            final Process proc = process;

            Future<String> stdoutFuture = IO_POOL.submit(() ->
                    new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            Future<String> stderrFuture = IO_POOL.submit(() ->
                    new String(proc.getErrorStream().readAllBytes(), StandardCharsets.UTF_8));

            long timeoutMs = ocrTimeoutMs;
            boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!finished) {
                TIMEOUT_COUNTER.incrementAndGet();
                lastCallTimedOut = true;
                process.destroyForcibly();
                log.warn("Tesseract CLI process timed out after {}ms on file: {}", timeoutMs, file.getName());
                return "";
            }

            int exitCode = process.exitValue();
            String stdout = stdoutFuture.get(2, TimeUnit.SECONDS);
            String stderr = stderrFuture.get(2, TimeUnit.SECONDS);

            if (exitCode != 0) {
                log.warn("Tesseract CLI process exited with code {} for {}. Stderr: {}. Subprocess isolated; JVM process intact.",
                        exitCode, file.getName(), stderr != null ? stderr.trim() : "none");
                return "";
            }

            return stdout != null ? stdout : "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Tesseract CLI process was interrupted for file: {}", file.getName());
            return "";
        } catch (Throwable t) {
            log.warn("Tesseract CLI execution failed safely: {}", t.getMessage());
            return "";
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    /**
     * Executes OCR in-process via Tess4J JNA with strict C API return-code validation
     * to prevent recog_all_words from executing on uninitialized state.
     */
    private String doOcrViaNative(BufferedImage bi) {
        if (!available) {
            return "";
        }
        // The JNA call cannot be interrupted, so bound the *request* thread
        // with a Future timeout. The daemon worker may linger inside native
        // code after a timeout; callers check isLastCallTimedOut() and stop
        // issuing further OCR instead of piling up more native calls.
        Future<String> future = NATIVE_POOL.submit(() -> doOcrViaNativeInternal(bi));
        try {
            String result = future.get(ocrTimeoutMs, TimeUnit.MILLISECONDS);
            return result != null ? result : "";
        } catch (TimeoutException e) {
            TIMEOUT_COUNTER.incrementAndGet();
            lastCallTimedOut = true;
            future.cancel(true);
            log.warn("Native Tesseract OCR timed out after {}ms; returning empty (native thread may linger)", ocrTimeoutMs);
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            future.cancel(true);
            return "";
        } catch (Throwable t) {
            log.warn("Native Tesseract OCR failed safely: {}", t.getMessage());
            return "";
        }
    }

    private String doOcrViaNativeInternal(BufferedImage bi) {
        if (!available) {
            return "";
        }
        TessAPI api;
        try {
            api = TessAPI.INSTANCE;
        } catch (Throwable t) {
            log.warn("SafeTesseract: Failed to link native Tesseract library via JNA: {}", t.getMessage());
            return "";
        }

        ITessAPI.TessBaseAPI handle = api.TessBaseAPICreate();
        if (handle == null) {
            log.warn("SafeTesseract: TessBaseAPICreate returned null handle");
            return "";
        }

        try {
            int initCode = api.TessBaseAPIInit3(handle, resolvedDatapath, "eng");
            if (initCode != 0) {
                log.warn("SafeTesseract: TessBaseAPIInit3 failed with code {} for datapath={}, lang=eng. Aborting recognition to prevent SIGSEGV.",
                        initCode, resolvedDatapath);
                return "";
            }
            // Once verified that init succeeded without errors, invoke super safely
            return super.doOCR(bi);
        } catch (Throwable t) {
            log.warn("SafeTesseract: Native recognition encountered error: {}", t.getMessage());
            return "";
        } finally {
            api.TessBaseAPIDelete(handle);
        }
    }

    private String doOcrViaNative(File file) {
        try {
            BufferedImage bi = ImageIO.read(file);
            if (bi != null) {
                return doOcrViaNative(bi);
            }
        } catch (Exception e) {
            log.warn("SafeTesseract: Unable to read file for native OCR: {}", e.getMessage());
        }
        return "";
    }
}
