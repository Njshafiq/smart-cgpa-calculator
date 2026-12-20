package com.smartcgpa.service.ocr;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Probes the Tesseract CLI + datapath once at startup on a daemon thread.
 *
 * <p>Round 1 probed lazily inside the first parse request (synchronized,
 * 2s budget): on a cold 0.15-CPU instance that probe could time out, the
 * failure was cached forever, and every parse fell back to native JNA OCR.
 * Warming up at startup moves the probe off the request path, caches the
 * success before the first upload, and logs exactly what was found
 * ({@code [OCR-WARMUP]}) so Render logs show the OCR state immediately.</p>
 *
 * <p>Never blocks startup or tests: the runner only spawns a daemon thread,
 * and a missing binary fails fast (existence check before spawn). Disable
 * with {@code app.ocr.warmup-enabled=false} / {@code OCR_WARMUP_ENABLED}.</p>
 */
@Component
public class OcrWarmupRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OcrWarmupRunner.class);

    private final boolean enabled;
    private final String tesseractDataPath;

    public OcrWarmupRunner(
            @Value("${app.ocr.warmup-enabled:true}") boolean enabled,
            @Value("${app.tesseract.datapath:C:/Program Files/Tesseract-OCR/tessdata}") String tesseractDataPath) {
        this.enabled = enabled;
        this.tesseractDataPath = tesseractDataPath;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            log.info("[OCR-WARMUP] stage=warmup-disabled");
            return;
        }
        Thread warmup = new Thread(this::warmUp, "ocr-warmup");
        warmup.setDaemon(true);
        warmup.start();
    }

    private void warmUp() {
        long t0 = System.currentTimeMillis();
        log.info("[OCR-WARMUP] stage=warmup-start");
        try {
            SafeTesseract ocr = SafeTesseract.create(tesseractDataPath);
            log.info("[OCR-WARMUP] stage=warmup-done available={} cli='{}' datapath='{}' elapsedMs={}",
                    ocr.isAvailable(),
                    ocr.getCliExecutable() != null ? ocr.getCliExecutable() : "none (native-only)",
                    ocr.getResolvedDatapath(),
                    System.currentTimeMillis() - t0);
        } catch (Throwable t) {
            // Warmup is best-effort; the first parse will probe again.
            log.warn("[OCR-WARMUP] stage=warmup-failed error={} elapsedMs={}",
                    t.getMessage(), System.currentTimeMillis() - t0);
        }
    }
}
