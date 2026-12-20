package com.smartcgpa.controller;

import com.smartcgpa.dto.ExtractionResultDto;
import com.smartcgpa.security.SecurityUtils;
import com.smartcgpa.service.MarksheetExtractionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/marksheet")
public class MarksheetUploadController {

    private static final Logger log = LoggerFactory.getLogger(MarksheetUploadController.class);

    /** MDC key carrying the per-request id into the extraction service logs. */
    public static final String REQ_ID_MDC_KEY = "reqId";

    private final MarksheetExtractionService marksheetExtractionService;

    public MarksheetUploadController(MarksheetExtractionService marksheetExtractionService) {
        this.marksheetExtractionService = marksheetExtractionService;
    }

    @PostMapping("/upload")
    public ResponseEntity<ExtractionResultDto> uploadMarksheet(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "aiConsent", required = false, defaultValue = "false") boolean aiConsent
    ) {
        String reqId = newReqId();
        MDC.put(REQ_ID_MDC_KEY, reqId);
        try {
            // Entry log first, before any storage/OCR work: the round-1 hang
            // produced no app log lines at all for the request, which made it
            // impossible to tell where it stalled. Size/type/consent only --
            // never the filename (may contain student PII).
            log.info("[PARSE][reqId={}] stage=controller-entry endpoint=/upload sizeBytes={} contentType={} aiConsent={}",
                    reqId, file != null ? file.getSize() : -1,
                    file != null ? file.getContentType() : null, aiConsent);
            UUID currentUserId = SecurityUtils.getCurrentUserId();
            ExtractionResultDto result = marksheetExtractionService.processMarksheet(currentUserId, file, aiConsent);
            log.info("[PARSE][reqId={}] stage=controller-exit endpoint=/upload subjects={} needsManualReview={} timedOut={}",
                    reqId, result.subjects().size(), result.needsManualReview(), result.timedOut());
            return ResponseEntity.ok(result);
        } finally {
            MDC.remove(REQ_ID_MDC_KEY);
        }
    }

    @PostMapping("/parse-guest")
    public ResponseEntity<ExtractionResultDto> parseGuestMarksheet(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "aiConsent", required = false, defaultValue = "false") boolean aiConsent
    ) {
        String reqId = newReqId();
        MDC.put(REQ_ID_MDC_KEY, reqId);
        try {
            log.info("[PARSE][reqId={}] stage=controller-entry endpoint=/parse-guest sizeBytes={} contentType={} aiConsent={}",
                    reqId, file != null ? file.getSize() : -1,
                    file != null ? file.getContentType() : null, aiConsent);
            ExtractionResultDto result = marksheetExtractionService.processEphemeralMarksheet(file, aiConsent);
            log.info("[PARSE][reqId={}] stage=controller-exit endpoint=/parse-guest subjects={} needsManualReview={} timedOut={}",
                    reqId, result.subjects().size(), result.needsManualReview(), result.timedOut());
            return ResponseEntity.ok(result);
        } finally {
            MDC.remove(REQ_ID_MDC_KEY);
        }
    }

    private static String newReqId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
