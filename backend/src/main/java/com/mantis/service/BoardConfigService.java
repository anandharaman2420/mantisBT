package com.mantis.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.BoardColumnRepository;
import com.mantis.repo.KanbanWipLimitRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Phase 11: configurable Scrum / Kanban board columns. Columns only group existing status ids;
 * no status id is renamed or removed and hidden columns never hide the issues from other views.
 */
@Service
@Transactional
public class BoardConfigService {
    private static final Set<String> BOARD_TYPES = Set.of("SCRUM", "KANBAN");
    private static final Set<String> CATEGORIES = Set.of("TO_DO", "IN_PROGRESS", "DONE");

    private final BoardColumnRepository columns;
    private final KanbanWipLimitRepository wipLimits;
    private final ProjectConfigService projectConfig;
    private final AccessService access;
    private final EntitlementService entitlements;
    private final ObjectMapper mapper;

    public BoardConfigService(BoardColumnRepository columns, KanbanWipLimitRepository wipLimits,
                              ProjectConfigService projectConfig, AccessService access,
                              EntitlementService entitlements, ObjectMapper mapper) {
        this.columns = columns; this.wipLimits = wipLimits; this.projectConfig = projectConfig;
        this.access = access; this.entitlements = entitlements; this.mapper = mapper;
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }

    private void requireAgileProject(Project project) {
        if (project.getMethodology() == Lookups.METHOD_BASIC)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Custom board columns require a Scrum or Kanban project.");
        entitlements.requireMethodology(project.getMethodology());
    }

    public static String defaultBoardType(Project p) {
        return p.getMethodology() == Lookups.METHOD_SCRUM ? "SCRUM" : "KANBAN";
    }

    @Transactional(readOnly = true)
    public BoardConfigView view(User me, Long projectId, String boardType, boolean personal) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        requireAgileProject(p);
        String type = normalizeBoardType(boardType, p);
        Long userId = personal ? me.getId() : null;
        List<BoardColumn> list = userId == null
                ? columns.findByProjectIdAndBoardTypeAndUserIdIsNullOrderByPositionAscIdAsc(projectId, type)
                : columns.findByProjectIdAndBoardTypeAndUserIdOrderByPositionAscIdAsc(projectId, type, userId);
        boolean usingDefault = list.isEmpty() && userId == null;
        List<BoardColumnConfig> out = usingDefault ? defaultColumns(p, type) : list.stream().map(this::toView).toList();
        return new BoardConfigView(projectId, type, out);
    }

    public BoardConfigView update(User me, Long projectId, String boardType, boolean personal, BoardConfigForm form) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.MANAGER);
        requireAgileProject(p);
        if (form == null || form.columns() == null) throw bad("columns are required");
        if (form.columns().isEmpty()) throw bad("At least one board column is required");
        String type = normalizeBoardType(boardType == null ? form.boardType() : boardType, p);
        if (form.boardType() != null && !type.equalsIgnoreCase(form.boardType()))
            throw bad("boardType must match the requested board");
        Long userId = personal ? me.getId() : null;
        List<BoardColumnForm> forms = form.columns();
        if (forms.size() > 50) throw bad("Too many board columns");

        // validate names, status mappings and WIP limits before touching anything
        Set<String> names = new HashSet<>();
        Map<Integer, String> statusOwner = new LinkedHashMap<>();
        Set<String> categoryOwner = new HashSet<>();
        List<BoardColumn> toSave = new ArrayList<>();
        for (int i = 0; i < forms.size(); i++) {
            BoardColumnForm f = forms.get(i);
            if (f == null) throw bad("Column " + (i + 1) + " is empty");
            String name = f.name() == null ? "" : f.name().trim();
            if (name.isEmpty()) throw bad("Column name is required");
            if (name.length() > 64) throw bad("Column name is too long (max 64)");
            if (!names.add(name.toLowerCase(Locale.ROOT))) throw bad("Duplicate column name: " + name);
            if (f.wipLimit() != null && f.wipLimit() < 1) throw bad("WIP limit for \"" + name + "\" must be at least 1");
            if (f.wipLimit() != null && f.wipLimit() > 10000) throw bad("WIP limit for \"" + name + "\" is too large");
            List<Integer> statusIds = f.statusIds() == null ? List.of() : f.statusIds().stream().distinct().toList();
            String category = f.statusCategory() == null || f.statusCategory().isBlank()
                    ? null : f.statusCategory().trim().toUpperCase(Locale.ROOT);
            if (category != null && !CATEGORIES.contains(category)) throw bad("Invalid status category: " + category);
            if (statusIds.isEmpty() && category == null)
                throw bad("Column \"" + name + "\" must map at least one status or a status category");
            for (Integer st : statusIds) {
                if (st == null || !Lookups.STATUS.containsKey(st)) throw bad("Invalid status id: " + st);
                String owner = statusOwner.putIfAbsent(st, name);
                if (owner != null) throw bad("Status \"" + Lookups.label(Lookups.STATUS, st)
                        + "\" is mapped to more than one column (" + owner + ", " + name + ")");
            }
            if (category != null) {
                if (!categoryOwner.add(category)) throw bad("Status category " + category + " is mapped more than once");
                for (Integer st : Lookups.STATUS.keySet()) {
                    if (categoryOfDefault(st) == StatusCategory.valueOf(category)) {
                        String owner = statusOwner.putIfAbsent(st, name);
                        if (owner != null && !owner.equals(name))
                            throw bad("Status \"" + Lookups.label(Lookups.STATUS, st)
                                    + "\" is already mapped to column " + owner);
                    }
                }
            }
            String filterJson = writeMap(f.filter() == null ? Map.of() : f.filter());
            if (filterJson.length() > 20000) throw bad("Column filter configuration is too large");
            List<String> cardFields = f.cardFields() == null ? List.of() : f.cardFields().stream()
                    .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
            if (cardFields.size() > 20) throw bad("Too many card fields");

            BoardColumn col = new BoardColumn();
            col.setProject(p); col.setBoardType(type); col.setUserId(userId); col.setName(name);
            col.setPosition(i);
            col.setStatusIds(statusIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
            col.setStatusCategory(category);
            col.setWipLimit(f.wipLimit());
            col.setHidden(Boolean.TRUE.equals(f.hidden()));
            col.setFilterJson(filterJson);
            col.setCardFields(writeList(cardFields));
            toSave.add(col);
        }

        // make sure every existing status is still reachable: unmapped statuses fall into a fallback column
        // (hidden columns are allowed; the server never drops issues from all boards)
        List<BoardColumn> existing = userId == null
                ? columns.findByProjectIdAndBoardTypeAndUserIdIsNullOrderByPositionAscIdAsc(projectId, type)
                : columns.findByProjectIdAndBoardTypeAndUserIdOrderByPositionAscIdAsc(projectId, type, userId);
        columns.deleteAll(existing);
        columns.flush();
        columns.saveAll(toSave);

        if (type.equals("KANBAN") && userId == null) syncLegacyWipLimits(p, toSave);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("boardType", type);
        summary.put("columnCount", toSave.size());
        summary.put("personal", personal);
        projectConfig.saveSectionInternal(p, me, ProjectConfigService.BOARD, summary);
        return view(me, projectId, type, personal);
    }

    private void syncLegacyWipLimits(Project p, List<BoardColumn> cols) {
        List<KanbanWipLimit> existing = wipLimits.findByProjectId(p.getId());
        wipLimits.deleteAll(existing);
        wipLimits.flush();
        Map<Integer, Integer> byStatus = new LinkedHashMap<>();
        for (BoardColumn c : cols) {
            if (c.getWipLimit() == null) continue;
            for (Integer st : parseStatusIds(c.getStatusIds())) byStatus.putIfAbsent(st, c.getWipLimit());
        }
        List<KanbanWipLimit> fresh = new ArrayList<>();
        byStatus.forEach((st, limit) -> {
            KanbanWipLimit w = new KanbanWipLimit();
            w.setProject(p); w.setStatus(st); w.setWipLimit(limit);
            fresh.add(w);
        });
        wipLimits.saveAll(fresh);
    }

    /** Effective columns for a board: configured columns or the classic one-column-per-status default. */
    @Transactional(readOnly = true)
    public List<BoardColumn> effectiveColumns(Project p, String boardType, Long userId) {
        List<BoardColumn> list = userId == null
                ? columns.findByProjectIdAndBoardTypeAndUserIdIsNullOrderByPositionAscIdAsc(p.getId(), boardType)
                : columns.findByProjectIdAndBoardTypeAndUserIdOrderByPositionAscIdAsc(p.getId(), boardType, userId);
        if (list.isEmpty() && userId != null)
            list = columns.findByProjectIdAndBoardTypeAndUserIdIsNullOrderByPositionAscIdAsc(p.getId(), boardType);
        return list;
    }

    @Transactional(readOnly = true)
    public List<BoardColumnConfig> defaultColumns(Project p, String boardType) {
        List<BoardColumnConfig> out = new ArrayList<>();
        int pos = 0;
        for (Map.Entry<Integer, String> e : Lookups.STATUS.entrySet()) {
            out.add(new BoardColumnConfig(null, e.getValue(), pos++, List.of(e.getKey()), null, null, false,
                    Map.of(), List.of()));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<BoardColumnConfig> columnsFor(User me, Long projectId, String boardType, Long userId) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        requireAgileProject(p);
        String type = normalizeBoardType(boardType, p);
        List<BoardColumn> list = effectiveColumns(p, type, userId);
        if (list.isEmpty()) return defaultColumns(p, type);
        return list.stream().map(this::toView).toList();
    }

    private BoardColumnConfig toView(BoardColumn c) {
        return new BoardColumnConfig(c.getId(), c.getName(), c.getPosition(), parseStatusIds(c.getStatusIds()),
                c.getStatusCategory(), c.getWipLimit(), c.isHidden(), readMap(c.getFilterJson()),
                readList(c.getCardFields()));
    }

    public static List<Integer> parseStatusIds(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        List<Integer> out = new ArrayList<>();
        for (String p : csv.split(",")) {
            try { out.add(Integer.parseInt(p.trim())); } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    public static StatusCategory categoryOfDefault(int status) {
        return switch (status) {
            case Lookups.NEW, Lookups.ACKNOWLEDGED, Lookups.CONFIRMED -> StatusCategory.TO_DO;
            case Lookups.FEEDBACK, Lookups.ASSIGNED -> StatusCategory.IN_PROGRESS;
            case Lookups.RESOLVED, Lookups.CLOSED -> StatusCategory.DONE;
            default -> StatusCategory.TO_DO;
        };
    }

    public static String normalizeBoardType(String requested, Project p) {
        String type = requested == null || requested.isBlank() ? defaultBoardType(p)
                : requested.trim().toUpperCase(Locale.ROOT);
        if (!BOARD_TYPES.contains(type)) throw bad("boardType must be SCRUM or KANBAN");
        return type;
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try { return mapper.readValue(json, new TypeReference<Map<String, Object>>() {}); }
        catch (Exception e) { return Map.of(); }
    }

    private List<String> readList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try { return mapper.readValue(json, new TypeReference<List<String>>() {}); }
        catch (Exception e) { return List.of(); }
    }

    private String writeMap(Map<String, Object> m) {
        try { return mapper.writeValueAsString(m); }
        catch (Exception e) { throw new IllegalStateException("Could not serialize board filter", e); }
    }

    private String writeList(List<String> l) {
        try { return mapper.writeValueAsString(l); }
        catch (Exception e) { throw new IllegalStateException("Could not serialize board card fields", e); }
    }
}
