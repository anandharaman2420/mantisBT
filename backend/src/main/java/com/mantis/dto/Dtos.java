package com.mantis.dto;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import com.mantis.domain.OrganizationRole;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** All request / response shapes of the REST API. */
public final class Dtos {
    private Dtos() {}

    public record UserRef(Long id, String username, String realname) {}
    public record OrganizationMembershipView(Long id, String name, String slug, OrganizationRole role) {}
    public record UserView(Long id, String username, String realname, String email, int accessLevel,
                           boolean enabled, boolean protectedUser, Instant dateCreated, Instant lastVisit,
                           boolean emailEnabled, OrganizationMembershipView activeOrganization,
                           List<OrganizationMembershipView> organizations) {}
    public record ManagedUserView(Long id, String username, String realname, String email, int accessLevel,
                                  boolean enabled, boolean protectedUser, Instant dateCreated, Instant lastVisit,
                                  boolean emailEnabled, List<ProjectAssignmentView> projectAssignments) {}
    public record Preferences(Boolean emailEnabled) {}
    public record UserForm(@NotBlank @Size(max = 191) String username, String realname, @Email String email,
                           String password, Integer accessLevel, Boolean enabled,
                           @Size(max = 200) List<@Valid ProjectAssignmentForm> projectAssignments) {}
    public record ProjectAssignmentForm(@NotNull Long projectId, @NotNull Integer accessLevel) {}
    public record ProjectAssignmentView(Long projectId, String projectName, int accessLevel) {}
    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}
    public record LoginResponse(String token, UserView user) {}
    public record OrganizationSwitchRequest(@NotNull Long organizationId) {}
    public record OrganizationSwitchResponse(String token, OrganizationMembershipView organization,
                                             OrganizationRole role) {}
    public record OrganizationCreateRequest(@NotBlank @Size(max = 128) String name,
                                            @Size(min = 2, max = 64)
                                            @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") String slug) {}
    public record OrganizationUpdateRequest(@NotBlank @Size(max = 128) String name) {}
    public record OrganizationView(Long id, String name, String slug, boolean enabled,
                                   OrganizationRole role, Instant createdAt) {}
    public record OrganizationMemberView(Long id, Long userId, String username, String realname,
                                         OrganizationRole role, boolean active, Instant createdAt) {}
    public record OrganizationMemberCreateRequest(@NotNull Long userId, @NotNull OrganizationRole role) {}
    public record OrganizationMemberRoleRequest(@NotNull OrganizationRole role) {}
    public record OrganizationMemberActiveRequest(@NotNull Boolean active) {}
    public record PlatformOrganizationStatusRequest(@NotNull Boolean enabled) {}
    public record ChangePassword(@NotBlank String currentPassword, @NotBlank @Size(min = 6) String newPassword) {}

    public record ProjectView(Long id, String name, int status, boolean enabled, int viewState,
                              String description, int myAccess, Long parentId, boolean inheritParent,
                              int methodology) {}
    public record ProjectForm(@NotBlank @Size(max = 128) String name, Integer status, Boolean enabled,
                              Integer viewState, String description,
                              /** parentId: null = unchanged, 0 = make top level */ Long parentId, Boolean inheritParent,
                              /** methodology: null = unchanged (create -> Basic) */ Integer methodology) {}
    public record CategoryView(Long id, String name, Long defaultHandlerId, String defaultHandlerName, boolean inherited) {}
    public record CategoryForm(@NotBlank @Size(max = 128) String name, Long defaultHandlerId) {}
    public record VersionView(Long id, String version, String description, boolean released, boolean obsolete,
                              Instant dateOrder, boolean inherited) {}
    public record VersionForm(@NotBlank @Size(max = 64) String version, String description,
                              Boolean released, Boolean obsolete) {}
    public record MemberView(Long userId, String username, String realname, int accessLevel) {}
    public record MemberForm(@NotNull Long userId, @NotNull Integer accessLevel) {}
    public record TagView(Long id, String name, String description) {}
    public record TagForm(@NotBlank @Size(max = 100) String name, String description) {}

    public record IssueSummary(Long id, Long projectId, String projectName, String summary, int status,
                               int resolution, int priority, int severity, UserRef reporter, UserRef handler,
                               String category, Instant dateSubmitted, Instant lastUpdated, int viewState,
                               boolean sticky, int issueType, Long parentIssueId, Long epicId,
                               Integer storyPoints) {}

    public record RelationshipView(Long id, int type, String typeLabel, Long otherIssueId, String otherSummary,
                                   int otherStatus) {}

    public record IssueView(Long id, Long projectId, String projectName, Long categoryId, String category,
                            String summary, String description, String stepsToReproduce, String additionalInformation,
                            int status, int resolution, int priority, int severity, int reproducibility,
                            int projection, int eta, UserRef reporter, UserRef handler, Long duplicateId,
                            String os, String osBuild, String platform, String version, String fixedInVersion,
                            String targetVersion, String build, int viewState, boolean sticky,
                            Instant dateSubmitted, Instant lastUpdated, List<String> tags, List<UserRef> monitors,
                            boolean monitoring, boolean canUpdate, boolean canChangeStatus, boolean canDelete,
                            boolean canAddNote, boolean canAttach, List<IssueFieldValue> customFields, int timeMinutes,
                            int issueType, Long parentIssueId, Long epicId, Integer storyPoints,
                            String acceptanceCriteria, LocalDate startDate, LocalDate dueDate) {}

    /** Used for create (nulls -> defaults) and update (nulls -> unchanged). */
    public record IssueForm(Long projectId, Long categoryId, @Size(max = 128) String summary, String description,
                            String stepsToReproduce, String additionalInformation, Integer priority,
                            Integer severity, Integer reproducibility, Integer status, Integer resolution,
                            Integer projection, Integer eta, Long handlerId, Boolean clearHandler, Long duplicateId,
                            String os, String osBuild, String platform, String version, String fixedInVersion,
                            String targetVersion, String build, Integer viewState, Boolean sticky,
                            List<String> tags, java.util.Map<Long, String> customFields,
                            Integer issueType, Long parentIssueId, Long epicId, Integer storyPoints,
                            String acceptanceCriteria, LocalDate startDate, LocalDate dueDate) {}

    public record StatusChange(@NotNull Integer status, Integer resolution, Long handlerId, Long duplicateId,
                               String note) {}

    // ---- agile issue hierarchy
    /** Create an Epic / User Story / Task / Subtask. The endpoint fixes issueType. */
    public record AgileIssueForm(@NotNull Long projectId, Long categoryId,
                                 @Size(max = 128) String summary, String description,
                                 Long parentIssueId, Long epicId, Integer storyPoints,
                                 String acceptanceCriteria, Integer priority, Integer severity,
                                 Long handlerId, LocalDate startDate, LocalDate dueDate,
                                 Map<Long, String> customFields) {}
    /** issueType is required; parentIssueId / epicId: null = unchanged, 0 = clear. */
    public record TypeParentForm(@NotNull Integer issueType, Long parentIssueId, Long epicId) {}
    public record StoryPointsForm(Integer storyPoints) {}
    public record AcceptanceCriteriaForm(String acceptanceCriteria) {}
    public record ParentIssueView(Long id, int issueType, String typeLabel, String summary, int status,
                                  String statusLabel) {}
    /** A node of the Epic -> Story -> Task/Bug/Subtask tree. */
    public record HierarchyNode(Long id, int issueType, String typeLabel, String summary, int status,
                                String statusLabel, UserRef assignee, Integer storyPoints,
                                Long parentIssueId, Long epicId, List<HierarchyNode> children) {}
    public record EpicHierarchy(Long id, String summary, int issueType, String typeLabel, int status,
                                String statusLabel, UserRef assignee, Integer storyPoints,
                                String acceptanceCriteria, LocalDate startDate, LocalDate dueDate,
                                List<HierarchyNode> children) {}

    public record NoteView(Long id, UserRef reporter, String text, int viewState, int noteType, int timeMinutes,
                           Instant dateSubmitted, Instant lastModified, boolean canEdit) {}
    /** timeMinutes: time spent (developers only, only when time tracking is enabled) */
    public record NoteForm(@NotBlank String text, Integer viewState, Integer noteType, Integer timeMinutes) {}

    public record AttachmentView(Long id, String title, String filename, Long filesize, String fileType,
                                 Instant dateAdded, boolean canDelete) {}

    public record HistoryView(Long id, UserRef user, String field, String oldValue, String newValue, int type,
                              Instant date) {}

    public record RelationshipForm(@NotNull Integer type, @NotNull Long otherIssueId) {}
    public record MonitorForm(Long userId) {}

    public record NewsView(Long id, Long projectId, UserRef poster, String headline, String body, int viewState,
                           boolean announcement, Instant datePosted) {}
    public record NewsForm(Long projectId, @NotBlank @Size(max = 64) String headline, @NotBlank String body,
                           Integer viewState, Boolean announcement) {}

    public record CustomFieldView(Long id, String name, int type, String possibleValues, String defaultValue,
                                  String validRegexp, int accessLevelR, int accessLevelRw, int lengthMin, int lengthMax,
                                  boolean requireReport, boolean requireUpdate, boolean displayReport,
                                  boolean displayUpdate, boolean displayResolved, boolean displayClosed, boolean filterBy,
                                  List<Long> projectIds, String description) {
        public CustomFieldView(Long id, String name, int type, String possibleValues, String defaultValue,
                               String validRegexp, int accessLevelR, int accessLevelRw, int lengthMin, int lengthMax,
                               boolean requireReport, boolean requireUpdate, boolean displayReport,
                               boolean displayUpdate, boolean displayResolved, boolean displayClosed, boolean filterBy,
                               List<Long> projectIds) {
            this(id, name, type, possibleValues, defaultValue, validRegexp, accessLevelR, accessLevelRw, lengthMin,
                    lengthMax, requireReport, requireUpdate, displayReport, displayUpdate, displayResolved,
                    displayClosed, filterBy, projectIds, "");
        }
    }
    public record CustomFieldForm(@NotBlank @Size(max = 64) String name, Integer type, String possibleValues,
                                  String defaultValue, String validRegexp, Integer accessLevelR, Integer accessLevelRw,
                                  Integer lengthMin, Integer lengthMax, Boolean requireReport, Boolean requireUpdate,
                                  Boolean displayReport, Boolean displayUpdate, Boolean displayResolved,
                                  Boolean displayClosed, Boolean filterBy, List<Long> projectIds,
                                  @Size(max = 2000) String description) {
        public CustomFieldForm(String name, Integer type, String possibleValues, String defaultValue, String validRegexp,
                               Integer accessLevelR, Integer accessLevelRw, Integer lengthMin, Integer lengthMax,
                               Boolean requireReport, Boolean requireUpdate, Boolean displayReport,
                               Boolean displayUpdate, Boolean displayResolved, Boolean displayClosed, Boolean filterBy,
                               List<Long> projectIds) {
            this(name, type, possibleValues, defaultValue, validRegexp, accessLevelR, accessLevelRw, lengthMin,
                    lengthMax, requireReport, requireUpdate, displayReport, displayUpdate, displayResolved,
                    displayClosed, filterBy, projectIds, null);
        }
    }
    public record FieldLinkForm(@NotNull Long fieldId, Integer sequence) {}
    /** one custom field of one issue (or of the report form): definition + current value */
    public record IssueFieldValue(Long fieldId, String name, int type, String value, List<String> options,
                                  boolean required, boolean canEdit) {}

    public record MoveForm(@NotNull Long projectId) {}
    public record CopyForm(Long projectId, Boolean copyNotes, Boolean copyAttachments, Boolean linkToOriginal) {}
    /** action: assign | status | priority | severity | view_state | category | fixed_in_version | target_version |
     *  sticky | add_note | add_tags | remove_tags | delete | move | copy */
    public record BulkRequest(@NotEmpty @Size(max = 200) List<Long> ids, @NotBlank String action, Integer intValue,
                              Long longValue, String text, Integer resolution) {}
    public record BulkFailure(Long issueId, String message) {}

    // ---- bulk project setup (categories, versions, members, copy from another project)
    public record RowMessage(int row, String value, String message) {}
    /** created / updated / skipped / removed counters + the rows that had a problem (first 200) */
    public record ImportResult(int created, int updated, int skipped, int removed, List<RowMessage> problems) {}
    public record BulkCategoryRow(String name, String assignee) {}
    public record BulkCategoryRequest(@NotEmpty @Size(max = 5000) List<BulkCategoryRow> rows) {}
    public record BulkVersionRow(String version, String description, Boolean released, Boolean obsolete) {}
    public record BulkVersionRequest(@NotEmpty @Size(max = 2000) List<BulkVersionRow> rows) {}
    /** user = username or e-mail; accessLevel null -> defaultLevel; email/realname only used when creating new users */
    public record BulkMemberRow(String user, Integer accessLevel, String email, String realname) {}
    public record BulkMemberRequest(@NotEmpty @Size(max = 2000) List<BulkMemberRow> rows, Integer defaultLevel,
                                    Boolean createMissing, String initialPassword) {}
    public record RemoveMembersRequest(@NotEmpty @Size(max = 2000) List<Long> userIds) {}
    public record CopyFromRequest(@NotNull Long sourceProjectId, Boolean categories, Boolean versions, Boolean members,
                                  Boolean customFields) {}
    public record CopyResult(int categories, int versions, int members, int customFields, List<RowMessage> problems) {}
    public record BulkResult(int succeeded, List<BulkFailure> failures) {}

    public record AppConfig(boolean timeTracking, String edition, List<String> features,
                            List<Integer> methodologies) {}
    public record TimeEntry(Long issueId, String summary, String projectName, UserRef user, Instant date, int minutes, String note) {}
    public record TimeUserTotal(UserRef user, long minutes) {}
    public record TimeReport(List<TimeEntry> entries, List<TimeUserTotal> byUser, long totalMinutes) {}

    /** one box of the "My View" page: the newest issues (max. 10) and the total number */
    public record MyViewBox(String key, String title, long total, List<IssueSummary> items) {}
    public record MyView(List<MyViewBox> boxes) {}

    public record PageResult<T>(List<T> items, long total, int page, int size) {}
    public record CountEntry(int key, String label, long count) {}
    public record SummaryView(long total, List<CountEntry> byStatus, List<CountEntry> byPriority,
                              List<CountEntry> bySeverity, long unassigned, long open) {}

    /** A safe allow-listed query condition (AND/OR joined with the previous condition). */
    public record QueryCondition(String field, String operator, String value, String join) {}

    /**
     * Phase 11 advanced filter criteria. Legacy saved filters (only the first 12 fields) still
     * deserialize because Jackson fills missing components with null. All new fields are optional.
     */
    public record FilterCriteria(Long projectId, List<Integer> status, Long handlerId, Long reporterId,
                                 Integer priority, Integer severity, Long categoryId, String q,
                                 Boolean hideClosed, String tag, String sortBy, String dir,
                                 List<Integer> issueTypes, List<String> statusCategories,
                                 Long epicId, Long parentIssueId, Long sprintId, String release,
                                 List<Long> assigneeIds, List<Long> reporterIds,
                                 List<Integer> priorities, List<Integer> severities,
                                 Map<String, String> customFields,
                                 Instant createdFrom, Instant createdTo,
                                 Instant updatedFrom, Instant updatedTo,
                                 Instant resolvedFrom, Instant resolvedTo,
                                 Instant dueFrom, Instant dueTo,
                                 Instant lastStatusChangeFrom, Instant lastStatusChangeTo,
                                 Integer ageMinDays, Integer ageMaxDays, String ageReference,
                                 Integer storyPointsMin, Integer storyPointsMax,
                                 List<String> labels,
                                 List<QueryCondition> conditions,
                                 List<String> columns,
                                 Integer issueType, String advanced) {
        /** Backwards compatible constructor for the phase 2-10 saved filter format. */
        public FilterCriteria(Long projectId, List<Integer> status, Long handlerId, Long reporterId,
                              Integer priority, Integer severity, Long categoryId, String q,
                              Boolean hideClosed, String tag, String sortBy, String dir) {
            this(projectId, status, handlerId, reporterId, priority, severity, categoryId, q, hideClosed,
                    tag, sortBy, dir,
                    null, null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null, null, null, null);
        }
    }
    public record SavedFilterView(Long id, String name, Long projectId, String projectName,
                                  UserRef user, boolean isPublic, FilterCriteria criteria,
                                  boolean editable, boolean shared) {
        public SavedFilterView(Long id, String name, Long projectId, String projectName,
                               UserRef user, boolean isPublic, FilterCriteria criteria) {
            this(id, name, projectId, projectName, user, isPublic, criteria, true, false);
        }
    }
    public record SavedFilterForm(@NotBlank @Size(max = 64) String name, @Positive Long projectId,
                                  Boolean isPublic, FilterCriteria criteria) {}

    // ---- API tokens (Mantis REST / SOAP clients)
    public record ApiTokenView(Long id, String name, Instant dateCreated, Instant dateLastUsed, boolean enabled) {}
    public record ApiTokenCreated(String token, ApiTokenView details) {}
    public record ApiTokenForm(@Size(max = 100) String name) {}

    // ---- Phase 8: Product Backlog & Sprint Management
    public record SprintSummaryRef(Long id, String name, String status) {}
    public record BacklogItemView(Long id, Long projectId, String projectName, String summary,
                                  int issueType, String typeLabel, int status, String statusLabel,
                                  int priority, String priorityLabel, UserRef handler, Integer storyPoints,
                                  Long parentIssueId, String parentSummary, Long epicId, String epicSummary,
                                  Integer backlogRank, Instant dateSubmitted, Instant lastUpdated,
                                  SprintSummaryRef sprint) {}
    public record BacklogReorderForm(@NotEmpty @Size(max = 2000) List<Long> issueIds) {}
    public record SprintForm(@NotBlank @Size(max = 128) String name, String goal,
                             LocalDate startDate, LocalDate endDate) {}
    public record SprintCompleteForm(String unfinishedAction, Long targetSprintId) {}
    public record SprintIssuesForm(List<Long> issueIds, Long issueId) {}
    public record SprintSummaryView(Long id, Long projectId, String projectName, String name, String goal,
                                    LocalDate startDate, LocalDate endDate, String status,
                                    int itemCount, int totalStoryPoints, int completedItemCount,
                                    int completedStoryPoints, UserRef createdBy, Instant createdAt,
                                    Instant updatedAt, Instant startedAt, Instant completedAt) {}
    public record SprintGroupCount(String key, String label, int count, int storyPoints) {}
    public record SprintAssigneeGroup(Long userId, String name, int totalCount, int completedCount,
                                      int totalStoryPoints, int completedStoryPoints) {}
    public record SprintHistoryView(Long id, UserRef user, String eventType, String details, Instant createdAt) {}
    public record SprintDashboardView(SprintSummaryView sprint, int totalItems, int totalStoryPoints,
                                      int completedItems, int completedStoryPoints, int remainingItems,
                                      int remainingStoryPoints, int unassignedItems,
                                      List<SprintGroupCount> byType, List<SprintGroupCount> byStatus,
                                      List<SprintAssigneeGroup> byAssignee, List<BacklogItemView> items,
                                      List<SprintHistoryView> history) {}

    // ---- Phase 9: Scrum & Kanban Boards
    public record BoardColumnView(int status, String label, int count, Integer wipLimit,
                                  Long columnId, String name, List<Integer> statusIds,
                                  String statusCategory, boolean hidden, List<String> cardFields) {
        /** Keeps the phase 9 constructor / JSON shape working for callers that do not configure columns. */
        public BoardColumnView(int status, String label, int count, Integer wipLimit) {
            this(status, label, count, wipLimit, null, label, List.of(status), null, false, List.of());
        }
    }
    public record ScrumBoardView(Long projectId, String projectName, SprintSummaryView activeSprint,
                                 List<BoardColumnView> columns, List<BacklogItemView> items) {}
    public record KanbanBoardView(Long projectId, String projectName,
                                  List<BoardColumnView> columns, List<BacklogItemView> items) {}
    public record WipLimitEntry(@NotNull Integer status, Integer wipLimit) {}
    public record WipLimitForm(@NotNull List<WipLimitEntry> limits) {}

    // ---- Phase 10: Agile Reports & Analytics (all historical, never based on current state only)
    public record StatusCategoryEntry(int status, String label, String category) {}
    public record BurndownPointView(LocalDate date, int remainingItems, int remainingStoryPoints,
                                    int completedItems, int completedStoryPoints,
                                    int scopeItems, int scopeStoryPoints) {}
    public record SprintBurndownView(Long sprintId, String sprintName, String sprintStatus,
                                     LocalDate startDate, LocalDate endDate,
                                     int totalItems, int totalStoryPoints, boolean historicalOnly,
                                     List<BurndownPointView> points, List<String> warnings) {}
    public record VelocitySprintView(Long sprintId, String sprintName, LocalDate startDate, LocalDate endDate,
                                     Instant completedAt, int committedItems, int committedStoryPoints,
                                     int completedItems, int completedStoryPoints,
                                     int addedItems, int addedStoryPoints,
                                     int removedItems, int removedStoryPoints) {}
    public record VelocityView(Long projectId, String projectName, String metric,
                               double averageCommitted, double averageCompleted,
                               int sprintCount, List<VelocitySprintView> sprints) {}
    public record ReportIssueView(Long issueId, String summary, int issueType, String typeLabel,
                                  int status, String statusLabel, Integer storyPoints, String assignee,
                                  boolean completed) {}
    public record SprintReportView(Long sprintId, String sprintName, String sprintStatus,
                                   LocalDate startDate, LocalDate endDate,
                                   int committedItems, int committedStoryPoints,
                                   int completedItems, int completedStoryPoints,
                                   int notCompletedItems, int notCompletedStoryPoints,
                                   List<ReportIssueView> completedIssues,
                                   List<ReportIssueView> notCompletedIssues,
                                   List<ReportIssueView> addedDuringSprint,
                                   List<ReportIssueView> removedDuringSprint,
                                   List<ReportIssueView> committedIssues,
                                   boolean historicalOnly) {}
    public record EpicProgressView(Long epicId, String summary, int status, String statusLabel,
                                   int totalIssues, int completedIssues, int totalStoryPoints,
                                   int completedStoryPoints, double percentComplete,
                                   LocalDate startDate, LocalDate targetDate) {}
    public record ReleaseProgressView(String version, boolean released, boolean obsolete,
                                      int totalIssues, int completedIssues, int totalStoryPoints,
                                      int completedStoryPoints, double percentComplete) {}
    public record WorkloadRow(Long userId, String name, int assignedItems, int openItems,
                              int inProgressItems, int doneItems, int storyPoints,
                              int doneStoryPoints, int completedInRange, int reopenedInRange) {}
    public record DeveloperWorkloadView(Long projectId, LocalDate from, LocalDate to, List<WorkloadRow> rows) {}
    public record SprintComparisonRow(Long sprintId, String sprintName, LocalDate startDate, LocalDate endDate,
                                      int committedItems, int committedStoryPoints, int completedItems,
                                      int completedStoryPoints, int addedItems, int removedItems,
                                      int notCompletedItems, int notCompletedStoryPoints) {}
    public record SprintComparisonView(Long projectId, List<SprintComparisonRow> sprints) {}
    public record HistoryDayPoint(LocalDate date, int created, int completed, int reopened,
                                  int statusChanges, int storyPointChanges, int sprintChanges) {}
    public record AgileHistoryView(Long projectId, LocalDate from, LocalDate to, int eventCount,
                                   boolean historicalOnly, List<HistoryDayPoint> days) {}
    public record ReportsOverviewView(Long projectId, String projectName,
                                      List<StatusCategoryEntry> statusCategories,
                                      List<SprintSummaryView> recentSprints,
                                      SprintBurndownView burndown, VelocityView velocity,
                                      List<EpicProgressView> epics, List<ReleaseProgressView> releases,
                                      DeveloperWorkloadView workload, AgileHistoryView history) {}

    // ================================================================ Phase 11

    // ---- project configuration
    public record ProjectConfigView(Long projectId, Map<String, Object> board, Map<String, Object> filter,
                                    Map<String, Object> customFields, Map<String, Object> bugAging,
                                    Map<String, Object> audit, Map<String, Object> dashboardDefaults,
                                    Map<String, Object> importExport, Map<String, Object> statusCategories,
                                    Map<String, Object> reportVisibility, Instant updatedAt, UserRef updatedBy) {}
    public record ProjectConfigSectionForm(Map<String, Object> config) {}
    public record ProjectConfigHistoryView(Long id, String section, String oldValue, String newValue,
                                           UserRef changedBy, Instant changedAt) {}

    // ---- board configuration
    public record BoardColumnConfig(Long id, String name, int position, List<Integer> statusIds,
                                    String statusCategory, Integer wipLimit, boolean hidden,
                                    Map<String, Object> filter, List<String> cardFields) {}
    public record BoardConfigView(Long projectId, String boardType, List<BoardColumnConfig> columns) {}
    public record BoardConfigForm(String boardType, List<BoardColumnForm> columns) {}
    public record BoardColumnForm(Long id, String name, Integer position, List<Integer> statusIds,
                                  String statusCategory, Integer wipLimit, Boolean hidden,
                                  Map<String, Object> filter, List<String> cardFields) {}

    // ---- bug aging
    public record BugAgingConfig(Integer warningDays, Integer highDays, Integer criticalDays,
                                 String reference, List<Integer> issueTypes, List<Integer> priorities,
                                 List<String> statusCategories, Boolean includeReopened) {
        public static BugAgingConfig defaults() {
            return new BugAgingConfig(8, 15, 31, "CREATED", List.of(10), List.of(40, 50, 60),
                    List.of("TO_DO", "IN_PROGRESS"), true);
        }
    }
    public record BugAgingItem(Long issueId, String summary, int issueType, String typeLabel,
                               int status, String statusLabel, int priority, String priorityLabel,
                               String assignee, int ageDays, String level, LocalDate dueDate,
                               Instant referenceDate) {}
    public record BugAgingReport(Long projectId, BugAgingConfig config, int total,
                                 Map<String, Long> byLevel, List<BugAgingItem> items,
                                 int page, int size) {}
    /** Issue-detail aging card. Ineligible issues return eligible=false and no level/age/reference. */
    public record IssueAgingView(Long issueId, Long projectId, boolean eligible, String level,
                                 Integer ageDays, LocalDate dueDate, Instant referenceDate,
                                 BugAgingConfig config) {}

    // ---- issue audit columns
    public record IssueAuditView(Long issueId, Map<String, Instant> timestamps, Map<String, String> users) {}
    public record AuditColumnConfig(List<String> columns) {}

    // ---- custom field configuration & hierarchy
    public record CustomFieldRuleView(Long id, Long fieldId, int issueType, boolean required,
                                      boolean visible, boolean editable, int editAccessLevel,
                                      int sequence, String defaultValue) {}
    public record CustomFieldRuleForm(Long id, Integer issueType, Boolean required, Boolean visible,
                                      Boolean editable, Integer editAccessLevel, Integer sequence,
                                      String defaultValue) {}
    public record CustomFieldConfigView(Long fieldId, String name, String description, int type,
                                        String possibleValues, String defaultValue, int accessLevelR,
                                        int accessLevelRw, boolean filterBy, List<CustomFieldRuleView> rules) {}

    // ---- dashboards
    public record DashboardView(Long id, Long projectId, String projectName, UserRef owner, String name,
                                String description, String visibility, int viewAccessLevel,
                                boolean isDefault, String layoutJson, String templateKey,
                                Instant createdAt, Instant updatedAt, boolean canEdit, boolean canDelete,
                                List<DashboardShareView> shares, int widgetCount) {}
    public record DashboardForm(@NotBlank @Size(max = 128) String name, @Size(max = 2000) String description,
                                String visibility, Integer viewAccessLevel, Boolean isDefault,
                                String layoutJson, String templateKey) {}
    public record DashboardShareView(Long id, UserRef user, int accessLevel, boolean canEdit) {}
    public record DashboardShareForm(Long userId, Integer accessLevel, Boolean canEdit) {}
    public record DashboardShareRequest(List<DashboardShareForm> shares) {}
    public record DashboardWidgetView(Long id, Long dashboardId, String widgetType, String title,
                                      Object query, String visualization, Object config,
                                      int position, int width, int height, Integer refreshSeconds) {}
    public record WidgetForm(String widgetType, String title, Object query, String visualization,
                             Object config, Integer position, Integer width, Integer height,
                             Integer refreshSeconds) {}
    public record DashboardLayoutItem(Long widgetId, Integer position, Integer width, Integer height) {}
    public record DashboardLayoutForm(List<DashboardLayoutItem> items) {}
    public record WidgetDataRequest(Object query, String groupBy, String metric, List<String> metrics,
                                    String visualization, String dateRange, Integer maxRows,
                                    Integer page, Integer size, String sortBy, String sortDir,
                                    List<String> columns) {}
    public record GroupValue(String key, String label, long count, double sum, double avg) {}
    public record SeriesPoint(String bucket, long created, long resolved, long count, double sum) {}
    public record WidgetDataResponse(String widgetType, String visualization, long total,
                                     Object value, List<GroupValue> groups, List<SeriesPoint> series,
                                     List<IssueSummary> rows, List<String> columns, String warning) {}
    public record WidgetCatalogItem(String key, String label, String category, String widgetType,
                                    String visualization, String description,
                                    Map<String, Object> defaultQuery, Map<String, Object> defaultConfig) {}
    public record QueryPreviewRequest(FilterCriteria criteria, String groupBy, String metric,
                                      String dateRange, Integer size) {}
    public record QueryPreviewResponse(long count, List<GroupValue> groups, List<IssueSummary> sample,
                                       String warning) {}

    // ---- Excel import / export
    public record ImportRowIssue(String sheet, int row, String field, String message, String severity,
                                 String externalKey) {}
    public record ImportRecordView(String sheet, int row, String externalKey, String action, String title,
                                   String parentKey, String issueType, List<String> messages) {}
    public record ImportReport(int totalRows, int valid, int create, int update, int skip, int reject,
                               Map<String, Integer> byType, List<ImportRowIssue> errors,
                               List<ImportRowIssue> warnings, List<ImportRecordView> records,
                               List<String> duplicateKeys, List<String> missingParents,
                               List<String> assigneeMappings, String templateVersion) {}
    public record ImportJobView(Long id, Long projectId, String filename, String mode, String status,
                                int totalRows, int newCount, int updatedCount, int skippedCount,
                                int failedCount, Instant createdAt, Instant startedAt, Instant finishedAt,
                                String errorMessage, ImportReport report) {}
    public record ImportResultView(ImportJobView job, ImportReport report) {}
}
