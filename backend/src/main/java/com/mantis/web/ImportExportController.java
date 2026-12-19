package com.mantis.web;

import com.mantis.dto.Dtos.*;
import com.mantis.security.CurrentUser;
import com.mantis.service.ExcelImportExportService;
import com.mantis.service.ExcelWorkbookService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * Phase 11: Excel templates, project export, import preview/execute, job tracking and
 * downloadable validation error reports.
 */
@RestController
@RequestMapping("/api/projects/{projectId}")
@Transactional
public class ImportExportController {
    private static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExcelImportExportService service;
    private final CurrentUser current;

    public ImportExportController(ExcelImportExportService service, CurrentUser current) {
        this.service = service;
        this.current = current;
    }

    // ------------------------------------------------------------------ templates

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> template(@PathVariable Long projectId,
                                           @RequestParam(defaultValue = "false") boolean sample) {
        byte[] bytes = service.template(current.get(), projectId, sample);
        return download(bytes, (sample ? "mantis-import-sample-" : "mantis-import-template-")
                + projectId + ".xlsx");
    }

    /** Alias used by the UI: GET /api/projects/{id}/export/template?sample=true */
    @GetMapping("/export/template")
    public ResponseEntity<byte[]> exportTemplate(@PathVariable Long projectId,
                                                 @RequestParam(defaultValue = "false") boolean sample) {
        return template(projectId, sample);
    }

    // ------------------------------------------------------------------ export

    @GetMapping("/export/excel")
    public ResponseEntity<byte[]> export(@PathVariable Long projectId,
                                         @RequestParam(defaultValue = "ALL") String scope,
                                         @RequestParam(required = false) Long filterId,
                                         @RequestParam(required = false) Long sprintId,
                                         @RequestParam(required = false) Long epicId,
                                         @RequestParam(required = false) List<Long> issueIds,
                                         @RequestParam(defaultValue = "false") boolean includeChildren,
                                         @RequestParam(required = false) Boolean includeAudit) {
        byte[] bytes = service.exportProject(current.get(), projectId, scope, filterId, sprintId, epicId,
                issueIds, includeChildren, includeAudit);
        return download(bytes, "mantis-export-" + projectId + "-" + LocalDate.now() + ".xlsx");
    }

    /** Alias: GET /api/projects/{id}/export?... */
    @GetMapping("/export")
    public ResponseEntity<byte[]> exportAlias(@PathVariable Long projectId,
                                              @RequestParam(defaultValue = "ALL") String scope,
                                              @RequestParam(required = false) Long filterId,
                                              @RequestParam(required = false) Long sprintId,
                                              @RequestParam(required = false) Long epicId,
                                              @RequestParam(required = false) List<Long> issueIds,
                                              @RequestParam(defaultValue = "false") boolean includeChildren,
                                              @RequestParam(required = false) Boolean includeAudit) {
        return export(projectId, scope, filterId, sprintId, epicId, issueIds, includeChildren, includeAudit);
    }

    /** Saved-filter export shorthand: GET /api/projects/{id}/export/filter/{filterId} */
    @GetMapping("/export/filter/{filterId}")
    public ResponseEntity<byte[]> exportByFilter(@PathVariable Long projectId, @PathVariable Long filterId,
                                                 @RequestParam(required = false) Boolean includeAudit) {
        byte[] bytes = service.exportProject(current.get(), projectId, "FILTER", filterId, null, null,
                null, false, includeAudit);
        return download(bytes, "mantis-export-filter-" + filterId + "-" + LocalDate.now() + ".xlsx");
    }

    // ------------------------------------------------------------------ import

    @PostMapping(value = "/import/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResultView preview(@PathVariable Long projectId,
                                    @RequestPart("file") MultipartFile file,
                                    @RequestParam(required = false) String mode) throws IOException {
        return service.preview(current.get(), projectId, file.getBytes(), file.getOriginalFilename(), mode);
    }

    @PostMapping(value = "/import/execute", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResultView execute(@PathVariable Long projectId,
                                    @RequestPart("file") MultipartFile file,
                                    @RequestParam(required = false) String mode,
                                    @RequestParam(required = false) Long jobId,
                                    @RequestParam(required = false) String idempotencyKey) throws IOException {
        return service.execute(current.get(), projectId, file.getBytes(), file.getOriginalFilename(),
                mode, jobId, idempotencyKey);
    }

    @GetMapping("/import/jobs")
    @Transactional(readOnly = true)
    public List<ImportJobView> jobs(@PathVariable Long projectId) {
        return service.jobs(current.get(), projectId);
    }

    @GetMapping("/import/jobs/{jobId}")
    @Transactional(readOnly = true)
    public ImportJobView job(@PathVariable Long projectId, @PathVariable Long jobId) {
        return service.job(current.get(), projectId, jobId);
    }

    @GetMapping("/import/jobs/{jobId}/errors")
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> errors(@PathVariable Long projectId, @PathVariable Long jobId) {
        byte[] bytes = service.errorReport(current.get(), projectId, jobId);
        return download(bytes, "mantis-import-errors-" + jobId + ".xlsx");
    }

    private static ResponseEntity<byte[]> download(byte[] bytes, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(XLSX);
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(filename, StandardCharsets.UTF_8).build());
        headers.setContentLength(bytes.length);
        headers.set("X-Content-Type-Options", "nosniff");
        return ResponseEntity.ok().headers(headers).body(bytes);
    }
}
