package com.mantis.service;

import com.mantis.domain.Lookups;
import com.mantis.dto.Dtos.ImportRowIssue;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.*;

/**
 * Phase 11: Apache POI / XLSX workbook writer + reader helpers shared by templates, project
 * exports, import parsing and downloadable error reports. All sheets use a real header row so
 * templates stay editable by end users and can be re-imported safely.
 */
@Service
public class ExcelWorkbookService {
    public static final String TEMPLATE_VERSION = "1.0";

    public static final String INSTRUCTIONS = "Instructions";
    public static final String PROJECT = "Project";
    public static final String EPICS = "Epics";
    public static final String STORIES = "Stories";
    public static final String TASKS = "Tasks";
    public static final String BUGS = "Bugs";
    public static final String SUBTASKS = "Subtasks";
    public static final String SPRINTS = "Sprints";
    public static final String RELEASES = "Releases";
    /** Excel forbids '/' in sheet names; the importer also accepts the conceptual "Users/Assignments" alias. */
    public static final String ASSIGNMENTS = "Users_Assignments";
    public static final String CUSTOM_FIELDS = "CustomFields";
    public static final String ISSUE_LINKS = "IssueLinks";

    public static final List<String> ISSUE_SHEETS = List.of(EPICS, STORIES, TASKS, BUGS, SUBTASKS);
    public static final Map<String, Integer> SHEET_ISSUE_TYPE = Map.of(
            EPICS, Lookups.TYPE_EPIC, STORIES, Lookups.TYPE_USER_STORY, TASKS, Lookups.TYPE_TASK,
            BUGS, Lookups.TYPE_BUG, SUBTASKS, Lookups.TYPE_SUBTASK);

    public static final List<String> ISSUE_HEADERS = List.of(
            "ExternalKey", "IssueType", "Summary", "Description", "StepsToReproduce",
            "AdditionalInformation", "Status", "Priority", "Severity", "Resolution", "Category",
            "Assignee", "Reporter", "StoryPoints", "AcceptanceCriteria", "StartDate", "DueDate",
            "EpicKey", "ParentKey", "TargetVersion", "FixedInVersion", "Sprint", "Tags", "ViewState",
            "Platform", "OS", "OSBuild", "Build", "Reproducibility", "Projection", "ETA", "Sticky",
            "AuditLastStatusChange", "AuditAssignedDate", "AuditResolvedDate", "AuditClosedDate",
            "AuditReopenedDate", "AuditFixedDate", "AuditLastCommentDate");

    public static final List<String> BASIC_ISSUE_HEADERS = List.of(
            "ExternalKey", "Summary", "Description", "StepsToReproduce", "AdditionalInformation",
            "Status", "Priority", "Severity", "Resolution", "Category", "Assignee", "Reporter",
            "TargetVersion", "FixedInVersion", "Tags", "ViewState", "Platform", "OS", "OSBuild",
            "Build", "Reproducibility", "Projection", "ETA", "Sticky", "AuditLastStatusChange",
            "AuditAssignedDate", "AuditResolvedDate", "AuditClosedDate", "AuditReopenedDate",
            "AuditFixedDate", "AuditLastCommentDate");

    public static final List<String> SPRINT_HEADERS = List.of(
            "SprintKey", "Name", "Status", "StartDate", "EndDate", "Goal", "IssueKey");

    public static final List<String> RELEASE_HEADERS = List.of(
            "Release", "Description", "Released", "Obsolete", "IssueKey");

    public static final List<String> ASSIGNMENT_HEADERS = List.of(
            "Username", "RealName", "Email", "ProjectAccessLevel", "AssignmentRole", "IssueKey");

    public static final List<String> CUSTOM_FIELD_HEADERS = List.of(
            "ExternalKey", "FieldName", "FieldValue", "FieldType");

    public static final List<String> LINK_HEADERS = List.of(
            "SourceKey", "TargetKey", "RelationshipType");

    public static final List<String> ALL_SHEETS = List.of(INSTRUCTIONS, PROJECT, EPICS, STORIES, TASKS, BUGS,
            SUBTASKS, SPRINTS, RELEASES, ASSIGNMENTS, CUSTOM_FIELDS, ISSUE_LINKS);
    public static final List<String> BASIC_SHEETS = List.of(INSTRUCTIONS, PROJECT, BUGS, RELEASES,
            CUSTOM_FIELDS, ISSUE_LINKS);

    // ------------------------------------------------------------------ templates

    public byte[] template(boolean sample) {
        return template(sample, Lookups.METHOD_SCRUM);
    }

    public byte[] template(boolean sample, int methodology) {
        boolean agile = methodology != Lookups.METHOD_BASIC;
        try (Workbook wb = new XSSFWorkbook()) {
            createStyles(wb);
            writeInstructions(wb, methodology);
            writeProject(wb, sample ? "Sample Project" : "", sample ? (agile ? 5 : 1) : 0,
                    sample ? "Use CREATE_OR_UPDATE for the sample file" : "");
            if (agile) {
                for (String sheet : ISSUE_SHEETS) createSheet(wb, sheet, ISSUE_HEADERS);
                createSheet(wb, SPRINTS, SPRINT_HEADERS);
                createSheet(wb, ASSIGNMENTS, ASSIGNMENT_HEADERS);
            } else {
                createSheet(wb, BUGS, BASIC_ISSUE_HEADERS);
            }
            createSheet(wb, RELEASES, RELEASE_HEADERS);
            createSheet(wb, CUSTOM_FIELDS, CUSTOM_FIELD_HEADERS);
            createSheet(wb, ISSUE_LINKS, LINK_HEADERS);

            if (sample) {
                if (agile) writeSampleRows(wb);
                else writeBasicSampleRows(wb);
            }
            return toBytes(wb);
        } catch (IOException e) {
            throw new IllegalStateException("Could not generate Excel template", e);
        }
    }

    private void writeBasicSampleRows(Workbook wb) {
        Map<String, Object> bug = new LinkedHashMap<>();
        bug.put("ExternalKey", "SAMPLE-BUG-1");
        bug.put("Summary", "Sample bug");
        bug.put("Description", "Something does not work as expected");
        bug.put("StepsToReproduce", "1. Run the application\n2. Observe the problem");
        bug.put("Status", "new");
        bug.put("Priority", "normal");
        bug.put("Severity", "minor");
        bug.put("Resolution", "open");
        bug.put("Reproducibility", "always");
        bug.put("ViewState", "public");
        appendMappedRow(sheet(wb, BUGS), BASIC_ISSUE_HEADERS, bug);
        appendRow(sheet(wb, RELEASES), List.of("1.0", "Sample release", "false", "false", ""));
    }

    private void writeSampleRows(Workbook wb) {
        String epicKey = "SAMPLE-EPIC-1";
        String storyKey = "SAMPLE-STORY-1";
        String taskKey = "SAMPLE-TASK-1";
        String bugKey = "SAMPLE-BUG-1";
        String subKey = "SAMPLE-SUB-1";

        appendRow(sheet(wb, EPICS), List.of(epicKey, "Epic", "Sample Epic", "Sample epic description",
                "", "", "new", "normal", "minor", "open", "General", "", "", "8", "Epic done when all stories are complete",
                "", "", "", "", "", "", "", "", "public", "", "", "", "", "always", "none", "none", "false",
                "", "", "", "", "", "", ""));
        appendRow(sheet(wb, STORIES), List.of(storyKey, "User Story", "Sample User Story",
                "As a user I want to import issues from Excel so that onboarding is fast.",
                "", "", "confirmed", "high", "major", "open", "General", "", "", "5", "Workbook imports cleanly",
                "", "", epicKey, epicKey, "1.0", "", "Sprint 1", "import,demo", "public", "", "", "", "",
                "always", "none", "none", "false", "", "", "", "", "", "", ""));
        appendRow(sheet(wb, TASKS), List.of(taskKey, "Task", "Implement sample task", "Validate sample rows",
                "", "", "assigned", "normal", "minor", "open", "General", "", "", "2", "", "", "", epicKey,
                storyKey, "1.0", "", "Sprint 1", "import", "public", "", "", "", "", "always", "none", "none",
                "false", "", "", "", "", "", "", ""));
        appendRow(sheet(wb, BUGS), List.of(bugKey, "Bug", "Sample bug", "Something does not work as expected",
                "1. Run import\n2. Inspect result", "", "new", "urgent", "major", "open", "General", "",
                "", "", "", "", "", epicKey, storyKey, "1.0", "", "", "bug", "public", "", "", "", "",
                "always", "none", "none", "false", "", "", "", "", "", "", ""));
        appendRow(sheet(wb, SUBTASKS), List.of(subKey, "Subtask", "Sample subtask", "Subtask for the sample bug",
                "", "", "new", "normal", "minor", "open", "General", "", "", "", "", "", "", epicKey, bugKey,
                "1.0", "", "", "", "public", "", "", "", "", "always", "none", "none", "false", "",
                "", "", "", "", "", ""));

        appendRow(sheet(wb, SPRINTS), List.of("Sprint 1", "Sprint 1", "FUTURE", "", "", "Sample sprint goal", storyKey));
        appendRow(sheet(wb, SPRINTS), List.of("Sprint 1", "Sprint 1", "FUTURE", "", "", "Sample sprint goal", taskKey));
        appendRow(sheet(wb, RELEASES), List.of("1.0", "Sample release", "false", "false", ""));
        appendRow(sheet(wb, ISSUE_LINKS), List.of(bugKey, taskKey, "related to"));
        appendRow(sheet(wb, CUSTOM_FIELDS), List.of(bugKey, "Example Field", "Example value", "String"));
    }

    private void writeInstructions(Workbook wb, int methodology) {
        Sheet s = wb.createSheet(INSTRUCTIONS);
        CellStyle title = wb.createCellStyle();
        Font f = wb.createFont(); f.setBold(true); f.setFontHeightInPoints((short) 14);
        title.setFont(f);
        int r = 0;
        boolean agile = methodology != Lookups.METHOD_BASIC;
        addText(s, r++, "MantisBT - Excel Import / Export Workbook", title);
        addText(s, r++, "Template version: " + TEMPLATE_VERSION, null);
        addText(s, r++, "", null);
        addText(s, r++, "How to use this workbook:", title);
        addText(s, r++, agile
                ? "1. Fill in the issue sheets (Epics, Stories, Tasks, Bugs, Subtasks). ExternalKey is required and must be unique inside the project."
                : "1. Fill in the Bugs sheet. ExternalKey is required and must be unique inside the project.", null);
        addText(s, r++, "2. ExternalKey is the stable key used to update an existing issue on re-import. Never change it for a row you want to update.", null);
        addText(s, r++, "3. Exported legacy issues use ISSUE-<id> as their key. Re-importing that key matches the same issue and never creates a duplicate.", null);
        if (agile) addText(s, r++, "4. ParentKey and EpicKey reference ExternalKey values. Parents are imported before children. Missing parents, circular parents and duplicate keys are reported and rejected.", null);
        addText(s, r++, "5. Import modes: CREATE_NEW (reject rows whose key already exists), UPDATE_EXISTING (only update existing rows), CREATE_OR_UPDATE (safe re-import).", null);
        addText(s, r++, "6. Dates use yyyy-MM-dd. Status / Priority / Severity / Resolution / ViewState accept either the label (e.g. new, normal, major, public) or the numeric Mantis id.", null);
        if (agile) addText(s, r++, "7. IssueType is implied by the sheet name. The optional IssueType cell must match the sheet (Epic, User Story, Task, Bug, Subtask).", null);
        addText(s, r++, "8. Assignee is a Mantis username. Unknown users or users without developer access are reported in warnings and left unassigned.", null);
        addText(s, r++, agile
                ? "9. Category, Release (TargetVersion / FixedInVersion) and Sprint values are created on demand when they do not exist yet; the preview lists a warning for each new value."
                : "9. Categories and Releases (TargetVersion / FixedInVersion) are created on demand when they do not exist yet; the preview lists a warning for each new value.", null);
        if (agile) addText(s, r++, "10. Sprints sheet: one row per sprint/issue membership. SprintKey identifies the sprint; Name, Status (FUTURE/ACTIVE/COMPLETED), StartDate, EndDate, Goal define it; IssueKey adds an issue.", null);
        addText(s, r++, "11. Releases sheet defines project versions. IssueKey is optional and sets the issue's target release to that version.", null);
        if (agile) addText(s, r++, "12. Users/Assignments sheet lists project members and issue assignments. Usernames are matched to existing users; users are never created by the importer.", null);
        addText(s, r++, "13. CustomFields sheet stores one row per issue and field: ExternalKey, FieldName, FieldValue, FieldType. FieldType is informational.", null);
        addText(s, r++, "14. IssueLinks sheet: SourceKey, TargetKey, RelationshipType (related to, duplicate of, parent of, child of, has duplicate, or the Mantis numeric id 0-4).", null);
        addText(s, r++, "15. Reporter, audit columns (Audit*) and timestamps are export-only and read-only on import. They are never overwritten with invented values.", null);
        addText(s, r++, "16. Passwords, tokens, authentication logs and secrets are never exported or imported.", null);
        addText(s, r++, "17. Preview first to download validation errors, then execute. Execution is transactional per row and tracked as an import job; retries with the same idempotency key return the original result.", null);
        s.setColumnWidth(0, 160 * 256);
    }

    private void writeProject(Workbook wb, String projectName, int issueCount, String modeHint) {
        Sheet s = wb.createSheet(PROJECT);
        headerRow(s, List.of("Key", "Value"));
        appendRow(s, List.of("TemplateVersion", TEMPLATE_VERSION));
        appendRow(s, List.of("ProjectName", projectName == null ? "" : projectName));
        appendRow(s, List.of("ExportedAt", Instant.now().toString()));
        appendRow(s, List.of("IssueCount", String.valueOf(issueCount)));
        appendRow(s, List.of("ModeHint", modeHint == null ? "" : modeHint));
    }

    // ------------------------------------------------------------------ export + error workbook builders

    public Workbook newWorkbook(boolean withInstructions) {
        return newWorkbook(withInstructions, Lookups.METHOD_SCRUM);
    }

    public Workbook newWorkbook(boolean withInstructions, int methodology) {
        Workbook wb = new XSSFWorkbook();
        createStyles(wb);
        if (withInstructions) writeInstructions(wb, methodology);
        return wb;
    }

    public Sheet createIssueSheet(Workbook wb, String name) {
        return createSheet(wb, name, ISSUE_HEADERS);
    }

    public Sheet createIssueSheet(Workbook wb, String name, List<String> headers) {
        return createSheet(wb, name, headers);
    }

    public Sheet createSprintSheet(Workbook wb) { return createSheet(wb, SPRINTS, SPRINT_HEADERS); }
    public Sheet createReleaseSheet(Workbook wb) { return createSheet(wb, RELEASES, RELEASE_HEADERS); }
    public Sheet createAssignmentSheet(Workbook wb) { return createSheet(wb, ASSIGNMENTS, ASSIGNMENT_HEADERS); }
    public Sheet createCustomFieldSheet(Workbook wb) { return createSheet(wb, CUSTOM_FIELDS, CUSTOM_FIELD_HEADERS); }
    public Sheet createLinkSheet(Workbook wb) { return createSheet(wb, ISSUE_LINKS, LINK_HEADERS); }

    public void writeProjectSheet(Workbook wb, String projectName, int issueCount, String modeHint) {
        writeProject(wb, projectName, issueCount, modeHint);
    }

    public void appendRow(Sheet sheet, List<?> values) {
        int last = sheet.getLastRowNum();
        Row row = sheet.createRow(last + 1);
        for (int i = 0; i < values.size(); i++) {
            Object v = values.get(i);
            Cell c = row.createCell(i);
            if (v == null) c.setBlank();
            else if (v instanceof Number n) c.setCellValue(n.doubleValue());
            else if (v instanceof Boolean b) c.setCellValue(b);
            else c.setCellValue(String.valueOf(v));
        }
    }

    private void appendMappedRow(Sheet sheet, List<String> headers, Map<String, ?> values) {
        appendRow(sheet, headers.stream()
                .map(header -> values.containsKey(header) ? values.get(header) : "")
                .toList());
    }

    private Sheet createSheet(Workbook wb, String name, List<String> headers) {
        Sheet s = wb.createSheet(name);
        headerRow(s, headers);
        for (int i = 0; i < headers.size(); i++) {
            s.setColumnWidth(i, Math.min(48, Math.max(12, headers.get(i).length() + 4)) * 256);
        }
        s.createFreezePane(0, 1);
        return s;
    }

    private void headerRow(Sheet s, List<String> headers) {
        Row row = s.createRow(0);
        CellStyle style = headerStyle(s.getWorkbook());
        for (int i = 0; i < headers.size(); i++) {
            Cell c = row.createCell(i);
            c.setCellValue(headers.get(i));
            if (style != null) c.setCellStyle(style);
        }
    }

    private CellStyle headerStyle(Workbook wb) {
        CellStyle st = wb.getCellStyleAt(0);
        // style index 1 is always the header style created by createStyles
        if (wb.getNumCellStyles() > 1) return wb.getCellStyleAt(1);
        return st;
    }

    private void createStyles(Workbook wb) {
        CellStyle header = wb.createCellStyle();
        Font hf = wb.createFont();
        hf.setBold(true);
        hf.setColor(IndexedColors.WHITE.getIndex());
        header.setFont(hf);
        header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        header.setAlignment(HorizontalAlignment.LEFT);
        header.setVerticalAlignment(VerticalAlignment.CENTER);
        header.setWrapText(true);
    }

    private void addText(Sheet s, int rownum, String text, CellStyle style) {
        Row row = s.createRow(rownum);
        Cell c = row.createCell(0);
        c.setCellValue(text == null ? "" : text);
        if (style != null) c.setCellStyle(style);
    }

    public byte[] toBytes(Workbook wb) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Could not write Excel workbook", e);
        }
    }

    public byte[] errorReport(List<ImportRowIssue> errors, List<ImportRowIssue> warnings) {
        try (Workbook wb = newWorkbook(false)) {
            Sheet s = wb.createSheet("ImportErrors");
            List<String> headers = List.of("Sheet", "Row", "Field", "Severity", "Message", "ExternalKey");
            headerRow(s, headers);
            List<ImportRowIssue> all = new ArrayList<>();
            if (errors != null) all.addAll(errors);
            if (warnings != null) all.addAll(warnings);
            for (ImportRowIssue e : all) {
                appendRow(s, List.of(safe(e.sheet()), String.valueOf(e.row()), safe(e.field()),
                        safe(e.severity()), safe(e.message()), safe(e.externalKey())));
            }
            for (int i = 0; i < headers.size(); i++) s.setColumnWidth(i, i == 4 ? 70 * 256 : 22 * 256);
            return toBytes(wb);
        } catch (IOException e) {
            throw new IllegalStateException("Could not write error report", e);
        }
    }

    private static String safe(String s) { return s == null ? "" : s; }

    // ------------------------------------------------------------------ reading helpers

    public Workbook open(byte[] bytes) {
        if (bytes == null || bytes.length == 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The uploaded file is empty");
        try {
            return WorkbookFactory.create(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read Excel workbook: " + e.getMessage());
        }
    }

    public Sheet sheet(Workbook wb, String name) {
        Sheet s = wb.getSheet(name);
        if (s != null) return s;
        if (ASSIGNMENTS.equals(name)) {
            for (String alias : List.of("Users/Assignments", "Users & Assignments", "UsersAssignments",
                    "Users", "Assignments")) {
                s = wb.getSheet(alias);
                if (s != null) return s;
            }
        }
        // case-insensitive fallback for hand-edited names
        for (int i = 0; i < wb.getNumberOfSheets(); i++) {
            if (wb.getSheetName(i).equalsIgnoreCase(name)) return wb.getSheetAt(i);
        }
        return null;
    }

    public static String normHeader(String s) {
        if (s == null) return "";
        return s.replace("*", "").replace(" ", "").replace("_", "").replace("-", "")
                .replace("/", "").trim().toLowerCase(Locale.ROOT);
    }

    public Map<String, Integer> headerMap(Sheet sheet) {
        Map<String, Integer> map = new LinkedHashMap<>();
        if (sheet == null) return map;
        Row header = sheet.getRow(sheet.getFirstRowNum());
        if (header == null) return map;
        for (Cell c : header) {
            String v = cellText(sheet.getWorkbook(), c, null, null);
            if (v != null && !v.isBlank()) map.putIfAbsent(normHeader(v), c.getColumnIndex());
        }
        return map;
    }

    public String cellText(Workbook wb, Cell cell, DataFormatter formatter, FormulaEvaluator eval) {
        if (cell == null) return "";
        DataFormatter fmt = formatter == null ? new DataFormatter(Locale.ROOT) : formatter;
        try {
            if (cell.getCellType() == CellType.FORMULA) {
                if (eval == null) eval = wb.getCreationHelper().createFormulaEvaluator();
                CellValue cv = eval.evaluate(cell);
                if (cv == null) return "";
                return switch (cv.getCellType()) {
                    case NUMERIC -> {
                        if (DateUtil.isCellDateFormatted(cell)) {
                            java.time.LocalDateTime dt = cv.getNumberValue() == 0 ? null
                                    : DateUtil.getLocalDateTime(cv.getNumberValue());
                            if (dt != null) {
                                yield dt.toLocalTime().toSecondOfDay() == 0 ? dt.toLocalDate().toString() : dt.toString();
                            }
                        }
                        double d = cv.getNumberValue();
                        yield d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
                    }
                    case BOOLEAN -> String.valueOf(cv.getBooleanValue());
                    case STRING -> cv.getStringValue();
                    default -> "";
                };
            }
            if (cell.getCellType() == CellType.BLANK) return "";
            if (cell.getCellType() == CellType.BOOLEAN) return cell.getBooleanCellValue() ? "true" : "false";
            if (cell.getCellType() == CellType.NUMERIC) {
                if (DateUtil.isCellDateFormatted(cell)) {
                    java.time.LocalDateTime dt = DateUtil.getLocalDateTime(cell.getNumericCellValue());
                    if (dt != null) return dt.toLocalTime().toSecondOfDay() == 0 ? dt.toLocalDate().toString()
                            : dt.toString().replace('T', ' ');
                }
                double d = cell.getNumericCellValue();
                if (d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf((long) d);
                return String.valueOf(d);
            }
            if (cell.getCellType() == CellType.STRING) return cell.getStringCellValue();
            return fmt.formatCellValue(cell);
        } catch (Exception e) {
            try { return fmt.formatCellValue(cell); } catch (Exception ignored) { return ""; }
        }
    }

    public List<SheetRow> readRows(Workbook wb, Sheet sheet, Set<String> wantedHeaders) {
        List<SheetRow> out = new ArrayList<>();
        if (sheet == null) return out;
        Map<String, Integer> headers = headerMap(sheet);
        DataFormatter formatter = new DataFormatter(Locale.ROOT);
        FormulaEvaluator eval = wb.getCreationHelper().createFormulaEvaluator();
        for (int r = sheet.getFirstRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row == null) continue;
            Map<String, String> values = new LinkedHashMap<>();
            Set<String> present = new LinkedHashSet<>();
            boolean any = false;
            for (Map.Entry<String, Integer> e : headers.entrySet()) {
                if (wantedHeaders != null && !wantedHeaders.contains(e.getKey())) continue;
                String v = cellText(wb, row.getCell(e.getValue()), formatter, eval);
                v = v == null ? "" : v.trim();
                values.put(e.getKey(), v);
                present.add(e.getKey());
                if (!v.isEmpty()) any = true;
            }
            if (any) out.add(new SheetRow(r + 1, values, present));
        }
        return out;
    }

    public record SheetRow(int rowNumber, Map<String, String> values, Set<String> presentColumns) {
        public String get(String header) {
            return values.getOrDefault(normHeader(header), "");
        }
        public boolean has(String header) {
            return presentColumns.contains(normHeader(header));
        }
    }
}
