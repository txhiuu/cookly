package com.cookly.moderation.service;

import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
import com.cookly.common.exception.BadRequestException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.community.entity.CommunityPost;
import com.cookly.community.entity.CommunityPostComment;
import com.cookly.community.repository.CommunityPostCommentRepository;
import com.cookly.community.repository.CommunityPostRepository;
import com.cookly.community.service.CommunityModerationService;
import com.cookly.interaction.entity.Comment;
import com.cookly.interaction.entity.Review;
import com.cookly.interaction.repository.CommentRepository;
import com.cookly.interaction.repository.ReviewRepository;
import com.cookly.interaction.service.CommentModerationService;
import com.cookly.interaction.service.InteractionTargetSupport;
import com.cookly.interaction.service.ReviewEtagSupport;
import com.cookly.interaction.service.ReviewModerationService;
import com.cookly.moderation.dto.AdminModerationReportDetailResponse;
import com.cookly.moderation.dto.AdminModerationReportSummaryResponse;
import com.cookly.moderation.dto.CreateReportRequest;
import com.cookly.moderation.dto.ModerateReportRequest;
import com.cookly.moderation.dto.ReportModerationLogResponse;
import com.cookly.moderation.dto.ReportReceiptResponse;
import com.cookly.moderation.entity.ModerationReport;
import com.cookly.moderation.entity.ReportModerationAction;
import com.cookly.moderation.entity.ReportModerationLog;
import com.cookly.moderation.entity.ReportReasonType;
import com.cookly.moderation.entity.ReportStatus;
import com.cookly.moderation.entity.ReportTargetType;
import com.cookly.moderation.repository.ModerationReportRepository;
import com.cookly.moderation.repository.ReportModerationLogRepository;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.service.RecipeService;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional user content reporting and Administrative moderation triage service.
 * Enforces visible-target resolution, self-report prevention, partial active uniqueness,
 * zero 24h dismiss cooldown ({@code R1-OPEN-02 DEFERRED}), no automatic hiding/rating mutation
 * on report submission, strong {@code ETag}/{@code If-Match} triage, evidence snapshot preservation,
 * and immutable {@code report_moderation_logs} audit logging.
 */
@Service
public class ReportServiceImpl implements ReportService {

    public static final int DEFAULT_PAGE_SIZE = 20;
    public static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_NOTE_LENGTH = 1000;
    private static final Sort DEFAULT_FIFO_SORT = Sort.by(
            Sort.Order.asc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "updatedAt", "status", "targetType", "id");
    private static final Set<String> ACTIVE_REPORT_UNIQUE_INDEXES = Set.of(
            "uq_reports_open_recipe",
            "uq_reports_open_review",
            "uq_reports_open_comment",
            "uq_reports_open_community_comment",
            "uq_reports_open_community_post"
    );

    private final ModerationReportRepository reportRepository;
    private final ReportModerationLogRepository logRepository;
    private final RecipeRepository recipeRepository;
    private final ReviewRepository reviewRepository;
    private final CommentRepository commentRepository;
    private final CommunityPostRepository communityPostRepository;
    private final CommunityPostCommentRepository communityPostCommentRepository;
    private final RecipeService recipeService;
    private final ReviewModerationService reviewModerationService;
    private final CommentModerationService commentModerationService;
    private final CommunityModerationService communityModerationService;
    private final InteractionTargetSupport targetSupport;
    private final UserMapper userMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public ReportServiceImpl(
            ModerationReportRepository reportRepository,
            ReportModerationLogRepository logRepository,
            RecipeRepository recipeRepository,
            ReviewRepository reviewRepository,
            CommentRepository commentRepository,
            CommunityPostRepository communityPostRepository,
            CommunityPostCommentRepository communityPostCommentRepository,
            RecipeService recipeService,
            ReviewModerationService reviewModerationService,
            CommentModerationService commentModerationService,
            CommunityModerationService communityModerationService,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            Clock clock
    ) {
        this(
                reportRepository,
                logRepository,
                recipeRepository,
                reviewRepository,
                commentRepository,
                communityPostRepository,
                communityPostCommentRepository,
                recipeService,
                reviewModerationService,
                commentModerationService,
                communityModerationService,
                targetSupport,
                userMapper,
                null,
                clock
        );
    }

    @Autowired
    public ReportServiceImpl(
            ModerationReportRepository reportRepository,
            ReportModerationLogRepository logRepository,
            RecipeRepository recipeRepository,
            ReviewRepository reviewRepository,
            CommentRepository commentRepository,
            CommunityPostRepository communityPostRepository,
            CommunityPostCommentRepository communityPostCommentRepository,
            RecipeService recipeService,
            ReviewModerationService reviewModerationService,
            CommentModerationService commentModerationService,
            CommunityModerationService communityModerationService,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            ObjectProvider<ApplicationEventPublisher> eventPublisherProvider,
            Clock clock
    ) {
        this.reportRepository = reportRepository;
        this.logRepository = logRepository;
        this.recipeRepository = recipeRepository;
        this.reviewRepository = reviewRepository;
        this.commentRepository = commentRepository;
        this.communityPostRepository = communityPostRepository;
        this.communityPostCommentRepository = communityPostCommentRepository;
        this.recipeService = recipeService;
        this.reviewModerationService = reviewModerationService;
        this.commentModerationService = commentModerationService;
        this.communityModerationService = communityModerationService;
        this.targetSupport = targetSupport;
        this.userMapper = userMapper;
        this.eventPublisher = eventPublisherProvider != null ? eventPublisherProvider.getIfAvailable() : null;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ReportReceiptResponse createReport(UUID reporterId, CreateReportRequest request) {
        if (request == null) {
            throw new BadRequestException("Report request must not be null");
        }
        if (request.targetType() == null || request.targetId() == null || request.reasonType() == null) {
            throw new BadRequestException("VALIDATION_ERROR", "targetType, targetId, and reasonType are required");
        }
        User reporter = targetSupport.requireActiveUser(reporterId);
        String reasonDetail = targetSupport.sanitizeOptionalPlainText(request.reasonDetail(), "reasonDetail", MAX_NOTE_LENGTH);

        ModerationReport report = buildValidatedReport(
                reporter,
                request.targetType(),
                request.targetId(),
                request.reasonType(),
                reasonDetail
        );

        final ModerationReport saved;
        try {
            saved = reportRepository.saveAndFlush(report);
        } catch (DataIntegrityViolationException ex) {
            if (isActiveReportDuplicateConstraint(ex)) {
                throw new DuplicateResourceException(
                        "REPORT_ALREADY_OPEN",
                        "You already have an open report pending review for this target"
                );
            }
            throw ex;
        }

        return new ReportReceiptResponse(
                saved.getId(),
                saved.getTargetType(),
                saved.resolveTargetId(),
                saved.getReasonType(),
                saved.getStatus(),
                saved.getCreatedAt()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AdminModerationReportSummaryResponse> getAdminReports(
            ReportStatus status,
            ReportTargetType targetType,
            ReportReasonType reasonType,
            Pageable pageable
    ) {
        Pageable normalized = normalizePageable(pageable);
        Specification<ModerationReport> spec = (root, query, cb) -> {
            if (query != null && query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("reporter", JoinType.LEFT);
                root.fetch("targetAuthor", JoinType.LEFT);
                root.fetch("resolvedBy", JoinType.LEFT);
            }
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (targetType != null) {
                predicates.add(cb.equal(root.get("targetType"), targetType));
            }
            if (reasonType != null) {
                predicates.add(cb.equal(root.get("reasonType"), reasonType));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<ModerationReport> page = reportRepository.findAll(spec, normalized);
        List<AdminModerationReportSummaryResponse> items = page.getContent().stream()
                .map(this::toSummaryResponse)
                .toList();
        return new PageImpl<>(items, normalized, page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public AdminModerationReportDetailResponse getAdminReportDetail(UUID reportId) {
        if (reportId == null) {
            throw new BadRequestException("Report ID must not be null");
        }
        ModerationReport report = reportRepository.findByIdWithUsers(reportId)
                .orElseThrow(() -> new ResourceNotFoundException("REPORT_NOT_FOUND", "Moderation report not found"));
        return buildDetailResponse(report);
    }

    @Override
    @Transactional
    public AdminModerationReportDetailResponse moderateReport(
            UUID reportId,
            UUID adminUserId,
            String ifMatchHeader,
            ModerateReportRequest request
    ) {
        if (reportId == null) {
            throw new BadRequestException("Report ID must not be null");
        }
        String validatedIfMatch = ReportEtagSupport.parseSingleStrongEtag(ifMatchHeader);
        if (request == null || request.action() == null) {
            throw new BadRequestException("VALIDATION_ERROR", "Moderation action is required");
        }
        String note = targetSupport.sanitizeOptionalPlainText(request.note(), "note", MAX_NOTE_LENGTH);
        User admin = targetSupport.requireActiveUser(adminUserId);

        ModerationReport report = reportRepository.findByIdForUpdate(reportId)
                .orElseThrow(() -> new ResourceNotFoundException("REPORT_NOT_FOUND", "Moderation report not found"));
        ReportEtagSupport.assertMatchesCurrent(validatedIfMatch, report);

        ReportStatus fromStatus = report.getStatus();
        ReportModerationAction action = request.action();
        Instant now = clock.instant();
        String targetSnapshotAtAction = null;

        switch (action) {
            case START_REVIEW -> {
                if (fromStatus != ReportStatus.OPEN) {
                    throw new UnprocessableEntityException(
                            "INVALID_REPORT_STATE_TRANSITION",
                            "Only OPEN reports can transition to IN_REVIEW"
                    );
                }
                report.startReview();
            }
            case HIDE_TARGET -> {
                requireOpenOrInReview(fromStatus);
                if (report.getTargetType() == ReportTargetType.RECIPE) {
                    throw new UnprocessableEntityException(
                            "INVALID_REPORT_ACTION",
                            "Use ARCHIVE_RECIPE rather than HIDE_TARGET to moderate a RECIPE target"
                    );
                }
                targetSnapshotAtAction = executeHideTarget(report, admin, note);
                report.resolveHidden(ReportModerationAction.HIDE_TARGET, note, admin, now);
            }
            case ARCHIVE_RECIPE -> {
                requireOpenOrInReview(fromStatus);
                if (report.getTargetType() != ReportTargetType.RECIPE) {
                    throw new UnprocessableEntityException(
                            "INVALID_REPORT_ACTION",
                            "ARCHIVE_RECIPE is only permitted when targetType is RECIPE"
                    );
                }
                UUID targetRecipeId = report.getTargetRecipeId();
                Recipe currentRecipe = recipeRepository.findById(targetRecipeId)
                        .orElseThrow(() -> new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found"));
                targetSnapshotAtAction = formatRecipeSnapshot(currentRecipe.getTitle(), currentRecipe.getSummary());
                // Archive via RecipeService so PUBLISHED -> ARCHIVED and V8 moderation_logs entry commit atomically.
                recipeService.archiveRecipe(targetRecipeId, admin.getId());
                report.resolveHidden(ReportModerationAction.ARCHIVE_RECIPE, note, admin, now);
            }
            case DISMISS -> {
                requireOpenOrInReview(fromStatus);
                report.resolveDismissed(note, admin, now);
            }
        }

        ModerationReport saved = reportRepository.saveAndFlush(report);
        ReportModerationLog auditEntry = new ReportModerationLog(
                saved,
                admin,
                action,
                fromStatus,
                saved.getStatus(),
                note,
                targetSnapshotAtAction,
                now
        );
        logRepository.saveAndFlush(auditEntry);

        publishModerationOutcomeNotifications(saved, action, admin.getId());

        return buildDetailResponse(saved);
    }

    private void publishModerationOutcomeNotifications(
            ModerationReport report,
            ReportModerationAction action,
            UUID adminUserId
    ) {
        if (eventPublisher == null || report == null) {
            return;
        }
        UUID reporterId = report.getReporter() != null ? report.getReporter().getId() : null;
        UUID targetAuthorId = report.getTargetAuthor() != null ? report.getTargetAuthor().getId() : null;

        switch (action) {
            case START_REVIEW -> {
                // Intermediate queue claim does not notify reporter or content author.
            }
            case HIDE_TARGET -> {
                if (reporterId != null && !Objects.equals(reporterId, adminUserId)) {
                    eventPublisher.publishEvent(CooklyNotificationEvent.of(
                            reporterId,
                            adminUserId,
                            NotificationEventType.REPORT_RESOLVED,
                            "Báo cáo vi phạm đã được xử lý",
                            "Quản trị viên đã xem xét báo cáo của bạn và thực hiện biện pháp xử lý phù hợp.",
                            NotificationReferenceType.MODERATION_REPORT,
                            report.getId(),
                            null,
                            "report:resolved:" + report.getId()
                    ));
                }
                UUID targetId = report.resolveTargetId();
                if (targetAuthorId != null && targetId != null && !Objects.equals(targetAuthorId, adminUserId)) {
                    eventPublisher.publishEvent(CooklyNotificationEvent.of(
                            targetAuthorId,
                            adminUserId,
                            NotificationEventType.CONTENT_HIDDEN_BY_MODERATION,
                            "Nội dung của bạn đã bị ẩn sau kiểm duyệt",
                            "Một nội dung của bạn đã bị ẩn do vi phạm tiêu chuẩn cộng đồng Cookly.",
                            toNotificationReferenceType(report.getTargetType()),
                            targetId,
                            null,
                            "content:hidden:" + report.getTargetType().name() + ":" + targetId
                    ));
                }
            }
            case ARCHIVE_RECIPE -> {
                // Recipe author already receives RECIPE_ARCHIVED via RecipeServiceImpl.archiveRecipe in this same transaction.
                if (reporterId != null && !Objects.equals(reporterId, adminUserId)) {
                    eventPublisher.publishEvent(CooklyNotificationEvent.of(
                            reporterId,
                            adminUserId,
                            NotificationEventType.REPORT_RESOLVED,
                            "Báo cáo công thức đã được xử lý",
                            "Quản trị viên đã xem xét báo cáo của bạn và chuyển công thức liên quan sang trạng thái lưu trữ.",
                            NotificationReferenceType.MODERATION_REPORT,
                            report.getId(),
                            null,
                            "report:resolved:" + report.getId()
                    ));
                }
            }
            case DISMISS -> {
                if (reporterId != null && !Objects.equals(reporterId, adminUserId)) {
                    eventPublisher.publishEvent(CooklyNotificationEvent.of(
                            reporterId,
                            adminUserId,
                            NotificationEventType.REPORT_DISMISSED,
                            "Báo cáo của bạn đã được xem xét",
                            "Quản trị viên đã xem xét báo cáo của bạn và ghi nhận nội dung chưa đủ căn cứ vi phạm.",
                            NotificationReferenceType.MODERATION_REPORT,
                            report.getId(),
                            resolveSafeDismissedTargetUrl(report),
                            "report:dismissed:" + report.getId()
                    ));
                }
            }
        }
    }

    private String resolveSafeDismissedTargetUrl(ModerationReport report) {
        return switch (report.getTargetType()) {
            case RECIPE -> recipeRepository.findById(report.getTargetRecipeId())
                    .filter(r -> !r.isDeleted() && r.isPublished() && r.getSlug() != null)
                    .map(r -> "/recipes/" + r.getSlug())
                    .orElse(null);
            case COMMUNITY_POST -> communityPostRepository.findById(report.getTargetCommunityPostId())
                    .filter(CommunityPost::isActive)
                    .map(p -> "/community/" + p.getId())
                    .orElse(null);
            case REVIEW -> reviewRepository.findByIdWithDetails(report.getTargetReviewId())
                    .filter(r -> r.isVisible() && !r.isDeleted() && r.getRecipe() != null && r.getRecipe().isPublished() && r.getRecipe().getSlug() != null)
                    .map(r -> "/recipes/" + r.getRecipe().getSlug())
                    .orElse(null);
            case COMMENT -> commentRepository.findByIdWithRecipeAndAuthor(report.getTargetCommentId())
                    .filter(c -> c.isActive() && c.getRecipe() != null && c.getRecipe().isPublished() && c.getRecipe().getSlug() != null)
                    .map(c -> "/recipes/" + c.getRecipe().getSlug())
                    .orElse(null);
            case COMMUNITY_COMMENT -> communityPostCommentRepository.findByIdWithPostAndAuthor(report.getTargetCommunityCommentId())
                    .filter(c -> c.isActive() && c.getPost() != null && c.getPost().isActive())
                    .map(c -> "/community/" + c.getPost().getId())
                    .orElse(null);
        };
    }

    private static NotificationReferenceType toNotificationReferenceType(ReportTargetType targetType) {
        return switch (targetType) {
            case RECIPE -> NotificationReferenceType.RECIPE;
            case REVIEW -> NotificationReferenceType.REVIEW;
            case COMMENT -> NotificationReferenceType.COMMENT;
            case COMMUNITY_POST -> NotificationReferenceType.COMMUNITY_POST;
            case COMMUNITY_COMMENT -> NotificationReferenceType.COMMUNITY_COMMENT;
        };
    }

    private ModerationReport buildValidatedReport(
            User reporter,
            ReportTargetType targetType,
            UUID targetId,
            ReportReasonType reasonType,
            String reasonDetail
    ) {
        return switch (targetType) {
            case RECIPE -> {
                Recipe recipe = recipeRepository.findWithDetailsByIdAndDeletedAtIsNull(targetId)
                        .filter(Recipe::isPublished)
                        .orElseThrow(() -> new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found"));
                User targetAuthor = recipe.getAuthor();
                assertNotSelfReport(reporter.getId(), targetAuthor);
                String snapshot = formatRecipeSnapshot(recipe.getTitle(), recipe.getSummary());
                yield ModerationReport.forRecipe(reporter, recipe, targetAuthor, snapshot, reasonType, reasonDetail);
            }
            case REVIEW -> {
                Review review = reviewRepository.findByIdWithDetails(targetId)
                        .filter(Review::isVisible)
                        .filter(r -> r.getRecipe() != null && r.getRecipe().isPublished() && !r.getRecipe().isDeleted())
                        .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Review not found"));
                User targetAuthor = review.getUser();
                assertNotSelfReport(reporter.getId(), targetAuthor);
                String snapshot = ReviewModerationService.formatReviewSnapshot(review.getRating(), review.getComment());
                yield ModerationReport.forReview(reporter, review, targetAuthor, snapshot, reasonType, reasonDetail);
            }
            case COMMENT -> {
                Comment comment = commentRepository.findByIdWithRecipeAndAuthor(targetId)
                        .filter(Comment::isActive)
                        .filter(c -> c.getRecipe() != null && c.getRecipe().isPublished() && !c.getRecipe().isDeleted())
                        .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found"));
                User targetAuthor = comment.getAuthor();
                assertNotSelfReport(reporter.getId(), targetAuthor);
                yield ModerationReport.forComment(reporter, comment, targetAuthor, comment.getContent(), reasonType, reasonDetail);
            }
            case COMMUNITY_COMMENT -> {
                CommunityPostComment comment = communityPostCommentRepository.findByIdWithPostAndAuthor(targetId)
                        .filter(CommunityPostComment::isActive)
                        .filter(c -> c.getPost() != null && c.getPost().isActive())
                        .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Community comment not found"));
                User targetAuthor = comment.getAuthor();
                assertNotSelfReport(reporter.getId(), targetAuthor);
                yield ModerationReport.forCommunityComment(reporter, comment, targetAuthor, comment.getContent(), reasonType, reasonDetail);
            }
            case COMMUNITY_POST -> {
                CommunityPost post = communityPostRepository.findByIdWithAuthorAndRecipe(targetId)
                        .filter(CommunityPost::isActive)
                        .orElseThrow(() -> new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found"));
                User targetAuthor = post.getAuthor();
                assertNotSelfReport(reporter.getId(), targetAuthor);
                String snapshot = CommunityModerationService.formatPostSnapshot(
                        post.getRecipeTitleSnapshot(),
                        post.getTitle(),
                        post.getContent()
                );
                yield ModerationReport.forCommunityPost(reporter, post, targetAuthor, snapshot, reasonType, reasonDetail);
            }
        };
    }

    private String executeHideTarget(ModerationReport report, User admin, String note) {
        return switch (report.getTargetType()) {
            case REVIEW -> reviewModerationService.hideReviewByModerationLocked(
                    report.getTargetReviewId(),
                    admin,
                    note
            );
            case COMMENT -> commentModerationService.hideCommentByModerationLocked(
                    report.getTargetCommentId(),
                    admin,
                    note
            );
            case COMMUNITY_COMMENT -> communityModerationService.hideCommentByModerationLocked(
                    report.getTargetCommunityCommentId(),
                    admin,
                    note
            );
            case COMMUNITY_POST -> communityModerationService.hidePostByModerationLocked(
                    report.getTargetCommunityPostId(),
                    admin,
                    note
            );
            case RECIPE -> throw new IllegalStateException("RECIPE targets must use ARCHIVE_RECIPE");
        };
    }

    private AdminModerationReportDetailResponse buildDetailResponse(ModerationReport report) {
        TargetLiveState liveState = resolveTargetLiveState(report);
        List<ReportModerationLogResponse> logs = logRepository
                .findAllByModerationReport_IdOrderByCreatedAtDescIdDesc(report.getId())
                .stream()
                .map(entry -> new ReportModerationLogResponse(
                        entry.getId(),
                        entry.getModerationReportId(),
                        entry.getActor() != null ? userMapper.toSummaryResponse(entry.getActor()) : null,
                        entry.getAction(),
                        entry.getFromStatus(),
                        entry.getToStatus(),
                        entry.getNote(),
                        entry.getTargetSnapshotAtAction(),
                        entry.getCreatedAt()
                ))
                .toList();

        return new AdminModerationReportDetailResponse(
                report.getId(),
                report.getTargetType(),
                report.resolveTargetId(),
                report.getReporter() != null ? userMapper.toSummaryResponse(report.getReporter()) : null,
                report.getTargetAuthor() != null ? userMapper.toSummaryResponse(report.getTargetAuthor()) : null,
                report.getTargetContentSnapshot(),
                liveState.state(),
                liveState.content(),
                liveState.reviewEtag(),
                report.getReasonType(),
                report.getReasonDetail(),
                report.getStatus(),
                report.getResolutionAction(),
                report.getResolutionNote(),
                report.getResolvedBy() != null ? userMapper.toSummaryResponse(report.getResolvedBy()) : null,
                report.getResolvedAt(),
                report.getVersion(),
                report.getCreatedAt(),
                report.getUpdatedAt(),
                logs
        );
    }

    private TargetLiveState resolveTargetLiveState(ModerationReport report) {
        return switch (report.getTargetType()) {
            case RECIPE -> recipeRepository.findById(report.getTargetRecipeId())
                    .map(r -> new TargetLiveState(
                            r.isDeleted() ? "DELETED" : r.getStatus().name(),
                            r.isDeleted() ? null : formatRecipeSnapshot(r.getTitle(), r.getSummary()),
                            null
                    ))
                    .orElse(new TargetLiveState("MISSING", null, null));
            case REVIEW -> reviewRepository.findById(report.getTargetReviewId())
                    .map(r -> new TargetLiveState(
                            r.isDeleted() ? "DELETED" : r.getModerationStatus().name(),
                            r.isDeleted() ? null : ReviewModerationService.formatReviewSnapshot(r.getRating(), r.getComment()),
                            ReviewEtagSupport.fromReview(r)
                    ))
                    .orElse(new TargetLiveState("MISSING", null, null));
            case COMMENT -> commentRepository.findById(report.getTargetCommentId())
                    .map(c -> new TargetLiveState(
                            c.getLifecycleStatus().name(),
                            c.isActive() ? c.getContent() : null,
                            null
                    ))
                    .orElse(new TargetLiveState("MISSING", null, null));
            case COMMUNITY_COMMENT -> communityPostCommentRepository.findById(report.getTargetCommunityCommentId())
                    .map(c -> new TargetLiveState(
                            c.getLifecycleStatus().name(),
                            c.isActive() ? c.getContent() : null,
                            null
                    ))
                    .orElse(new TargetLiveState("MISSING", null, null));
            case COMMUNITY_POST -> communityPostRepository.findById(report.getTargetCommunityPostId())
                    .map(p -> new TargetLiveState(
                            p.getStatus().name(),
                            p.isDeleted() ? null : CommunityModerationService.formatPostSnapshot(
                                    p.getRecipeTitleSnapshot(),
                                    p.getTitle(),
                                    p.getContent()
                            ),
                            null
                    ))
                    .orElse(new TargetLiveState("MISSING", null, null));
        };
    }

    private AdminModerationReportSummaryResponse toSummaryResponse(ModerationReport report) {
        return new AdminModerationReportSummaryResponse(
                report.getId(),
                report.getTargetType(),
                report.resolveTargetId(),
                report.getReporter() != null ? userMapper.toSummaryResponse(report.getReporter()) : null,
                report.getTargetAuthor() != null ? userMapper.toSummaryResponse(report.getTargetAuthor()) : null,
                report.getTargetContentSnapshot(),
                report.getReasonType(),
                report.getReasonDetail(),
                report.getStatus(),
                report.getResolutionAction(),
                report.getResolutionNote(),
                report.getResolvedBy() != null ? userMapper.toSummaryResponse(report.getResolvedBy()) : null,
                report.getResolvedAt(),
                report.getVersion(),
                report.getCreatedAt(),
                report.getUpdatedAt()
        );
    }

    private static void assertNotSelfReport(UUID reporterId, User targetAuthor) {
        if (targetAuthor == null || Objects.equals(reporterId, targetAuthor.getId())) {
            throw new UnprocessableEntityException(
                    "SELF_REPORT_NOT_ALLOWED",
                    "Users cannot report their own content"
            );
        }
    }

    private static void requireOpenOrInReview(ReportStatus status) {
        if (status != ReportStatus.OPEN && status != ReportStatus.IN_REVIEW) {
            throw new UnprocessableEntityException(
                    "INVALID_REPORT_STATE_TRANSITION",
                    "Report has already been resolved in status " + status
            );
        }
    }

    private static boolean isActiveReportDuplicateConstraint(DataIntegrityViolationException ex) {
        return PostgresConstraintUtils.findUniqueConstraintViolationName(ex)
                .map(ACTIVE_REPORT_UNIQUE_INDEXES::contains)
                .orElse(false);
    }

    private static String formatRecipeSnapshot(String title, String summary) {
        StringBuilder sb = new StringBuilder("[Recipe: ");
        sb.append(title != null ? title.trim() : "");
        sb.append("]");
        if (summary != null && !summary.isBlank()) {
            sb.append(" ").append(summary.trim());
        }
        return sb.toString().trim();
    }

    private Pageable normalizePageable(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, DEFAULT_PAGE_SIZE, DEFAULT_FIFO_SORT);
        }
        Pageable normalized = PaginationUtils.normalizePageable(pageable, DEFAULT_FIFO_SORT, ALLOWED_SORT_FIELDS, "report");
        int clampedSize = Math.min(normalized.getPageSize(), MAX_PAGE_SIZE);
        Sort sort = targetSupport.withDeterministicIdTieBreaker(normalized.getSort());
        return PageRequest.of(normalized.getPageNumber(), clampedSize, sort);
    }

    private record TargetLiveState(String state, String content, String reviewEtag) {
    }
}
