package com.cookly.category.service;

import com.cookly.category.dto.CategoryDashboardStatistics;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.dto.UpdateCategoryRequest;
import com.cookly.category.entity.Category;
import com.cookly.category.mapper.CategoryMapper;
import com.cookly.category.repository.CategoryRepository;
import com.cookly.category.repository.CategorySpecifications;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.common.util.PaginationUtils;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.service.MediaAssetBindingService;
import com.cookly.media.service.ResolvedCatalogImage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class CategoryServiceImpl implements CategoryService {

    private static final int MAX_SEARCH_KEYWORD_LENGTH = 100;
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]*$");
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.asc("sortOrder"),
            Sort.Order.asc("name")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "sortOrder", "name", "code", "slug", "active", "createdAt", "updatedAt"
    );

    private final CategoryRepository categoryRepository;
    private final CategoryMapper categoryMapper;
    private final Clock clock;
    private final List<CategoryDeletionGuard> deletionGuards;
    private final MediaAssetBindingService mediaAssetBindingService;

    public CategoryServiceImpl(
            CategoryRepository categoryRepository,
            CategoryMapper categoryMapper,
            Clock clock
    ) {
        this(categoryRepository, categoryMapper, clock, List.of(), null);
    }

    public CategoryServiceImpl(
            CategoryRepository categoryRepository,
            CategoryMapper categoryMapper,
            Clock clock,
            List<CategoryDeletionGuard> deletionGuards
    ) {
        this(categoryRepository, categoryMapper, clock, deletionGuards, null);
    }

    @Autowired
    public CategoryServiceImpl(
            CategoryRepository categoryRepository,
            CategoryMapper categoryMapper,
            Clock clock,
            List<CategoryDeletionGuard> deletionGuards,
            MediaAssetBindingService mediaAssetBindingService
    ) {
        this.categoryRepository = Objects.requireNonNull(categoryRepository, "categoryRepository must not be null");
        this.categoryMapper = Objects.requireNonNull(categoryMapper, "categoryMapper must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.deletionGuards = deletionGuards == null ? List.of() : List.copyOf(deletionGuards);
        this.mediaAssetBindingService = mediaAssetBindingService;
    }

    @Override
    @Transactional
    public CategoryResponse create(CreateCategoryRequest request) {
        return create(null, request);
    }

    @Override
    @Transactional
    public CategoryResponse create(UUID adminActorId, CreateCategoryRequest request) {
        Objects.requireNonNull(request, "CreateCategoryRequest must not be null");

        String normalizedCode = normalizeAndValidateCode(request.code());
        String normalizedName = normalizeAndValidateName(request.name());
        String resolvedSlug = resolveAndValidateSlug(request.slug(), normalizedName);
        String description = NormalizationUtils.rejectHtmlMarkup(
                NormalizationUtils.trimToNull(request.description(), 2000, "description"),
                "description"
        );
        String rawImageUrl = NormalizationUtils.normalizeHttpUrl(request.imageUrl(), "imageUrl");
        String rawImagePublicId = NormalizationUtils.trimToNull(request.imagePublicId(), 255, "imagePublicId");
        int sortOrder = resolveSortOrder(request.sortOrder());
        boolean active = request.active() == null || request.active();

        assertUniqueForCreate(normalizedCode, normalizedName, resolvedSlug);

        ResolvedCatalogImage resolvedImage = mediaAssetBindingService != null
                ? mediaAssetBindingService.resolveCatalogImageForCreate(
                        adminActorId,
                        true,
                        MediaAssetScope.CATEGORY_IMAGE,
                        rawImagePublicId,
                        rawImageUrl
                )
                : new ResolvedCatalogImage(rawImagePublicId, rawImageUrl);

        Category category = new Category(
                normalizedCode,
                normalizedName,
                resolvedSlug,
                description,
                resolvedImage.imageUrl(),
                resolvedImage.publicId(),
                sortOrder,
                active
        );
        Category saved = persistCategory(category);
        return categoryMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public CategoryResponse update(UUID categoryId, UpdateCategoryRequest request) {
        return update(null, categoryId, request);
    }

    @Override
    @Transactional
    public CategoryResponse update(UUID adminActorId, UUID categoryId, UpdateCategoryRequest request) {
        Objects.requireNonNull(request, "UpdateCategoryRequest must not be null");
        Category category = lockNonDeletedOrThrow(categoryId);

        String normalizedCode = normalizeAndValidateCode(request.code());
        String normalizedName = normalizeAndValidateName(request.name());
        String resolvedSlug = resolveAndValidateSlug(request.slug(), normalizedName);
        String description = NormalizationUtils.rejectHtmlMarkup(
                NormalizationUtils.trimToNull(request.description(), 2000, "description"),
                "description"
        );
        String rawImageUrl = NormalizationUtils.normalizeHttpUrl(request.imageUrl(), "imageUrl");
        String rawImagePublicId = NormalizationUtils.trimToNull(request.imagePublicId(), 255, "imagePublicId");
        int sortOrder = resolveSortOrder(request.sortOrder());
        boolean active = request.active() != null ? request.active() : category.isActive();

        assertUniqueForUpdate(category.getId(), normalizedCode, normalizedName, resolvedSlug);

        String previousPublicId = NormalizationUtils.trimToNull(category.getImagePublicId());
        ResolvedCatalogImage resolvedImage = mediaAssetBindingService != null
                ? mediaAssetBindingService.resolveCatalogImageForUpdate(
                        adminActorId,
                        true,
                        MediaAssetScope.CATEGORY_IMAGE,
                        previousPublicId,
                        category.getImageUrl(),
                        rawImagePublicId,
                        rawImageUrl
                )
                : new ResolvedCatalogImage(rawImagePublicId, rawImageUrl);

        category.setCode(normalizedCode);
        category.setName(normalizedName);
        category.setSlug(resolvedSlug);
        category.setDescription(description);
        category.setImageUrl(resolvedImage.imageUrl());
        category.setImagePublicId(resolvedImage.publicId());
        category.setSortOrder(sortOrder);
        category.setActive(active);

        Category saved = persistCategory(category);
        if (mediaAssetBindingService != null
                && previousPublicId != null
                && !Objects.equals(previousPublicId, saved.getImagePublicId())) {
            mediaAssetBindingService.releaseRemovedAssets(List.of(previousPublicId));
        }
        return categoryMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public CategoryResponse updateStatus(UUID categoryId, boolean active) {
        Category category = findNonDeletedOrThrow(categoryId);
        category.setActive(active);
        Category saved = persistCategory(category);
        return categoryMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public void softDelete(UUID categoryId) {
        if (categoryId == null) {
            throw new BadRequestException("Category ID must not be null");
        }
        Category category = categoryRepository.findByIdAndDeletedAtIsNullForUpdate(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
        for (CategoryDeletionGuard guard : deletionGuards) {
            guard.assertCanSoftDelete(category.getId());
        }
        category.softDelete(clock.instant());
        categoryRepository.saveAndFlush(category);
    }

    @Override
    @Transactional(readOnly = true)
    public CategoryResponse getById(UUID categoryId) {
        return categoryMapper.toResponse(findNonDeletedOrThrow(categoryId));
    }

    @Override
    @Transactional(readOnly = true)
    public CategorySummaryResponse getActiveBySlug(String slug) {
        String normalizedSlug = normalizeLookupSlug(slug);
        Category category = categoryRepository.findBySlugIgnoreCaseAndActiveTrueAndDeletedAtIsNull(normalizedSlug)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
        return categoryMapper.toSummaryResponse(category);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CategorySummaryResponse> listActiveCategories(Pageable pageable) {
        Pageable normalizedPageable = normalizePageable(pageable, DEFAULT_SORT);
        return categoryRepository.findAllByActiveTrueAndDeletedAtIsNull(normalizedPageable)
                .map(categoryMapper::toSummaryResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CategoryResponse> searchCategories(String keyword, Boolean active, Pageable pageable) {
        String normalizedKeyword = NormalizationUtils.collapseWhitespace(keyword);
        if (normalizedKeyword != null && normalizedKeyword.length() > MAX_SEARCH_KEYWORD_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_LONG",
                    "Search keyword must not exceed " + MAX_SEARCH_KEYWORD_LENGTH + " characters"
            );
        }
        Pageable normalizedPageable = normalizePageable(pageable, DEFAULT_SORT);
        return categoryRepository.findAll(CategorySpecifications.buildFilter(normalizedKeyword, active), normalizedPageable)
                .map(categoryMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Category requireUsableCategory(UUID categoryId) {
        if (categoryId == null) {
            throw new BadRequestException("Category ID must not be null");
        }
        Category category = findNonDeletedOrThrow(categoryId);
        if (!category.isActive()) {
            throw new BadRequestException("CATEGORY_INACTIVE", "Category is currently inactive");
        }
        return category;
    }

    @Override
    @Transactional
    public Category requireUsableCategoryForReference(UUID categoryId) {
        if (categoryId == null) {
            throw new BadRequestException("Category ID must not be null");
        }
        return categoryRepository.findByIdAndActiveTrueAndDeletedAtIsNullForShare(categoryId)
                .orElseGet(() -> {
                    if (categoryRepository.findByIdAndDeletedAtIsNull(categoryId).isPresent()) {
                        throw new BadRequestException("CATEGORY_INACTIVE", "Category is currently inactive");
                    }
                    throw new ResourceNotFoundException("Category not found");
                });
    }

    @Override
    @Transactional(readOnly = true)
    public Category requireUsableCategoryByCode(String code) {
        String normalizedCode = NormalizationUtils.normalizeCode(code);
        if (normalizedCode == null) {
            throw new BadRequestException("Category code must not be blank");
        }
        Category category = categoryRepository.findByCodeIgnoreCaseAndDeletedAtIsNull(normalizedCode)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found for code: " + normalizedCode));
        if (!category.isActive()) {
            throw new BadRequestException("CATEGORY_INACTIVE", "Category is currently inactive: " + normalizedCode);
        }
        return category;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Category> findNonDeletedByCodes(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Map.of();
        }
        Set<String> lowerCodes = new LinkedHashSet<>();
        for (String raw : codes) {
            String normalized = NormalizationUtils.normalizeCode(raw);
            if (normalized != null) {
                lowerCodes.add(normalized.toLowerCase(Locale.ROOT));
            }
        }
        if (lowerCodes.isEmpty()) {
            return Map.of();
        }
        return categoryRepository.findAllNonDeletedByLowerCodes(lowerCodes).stream()
                .collect(Collectors.toMap(
                        category -> category.getCode().toUpperCase(Locale.ROOT),
                        Function.identity(),
                        (first, second) -> first,
                        LinkedHashMap::new
                ));
    }

    private Category findNonDeletedOrThrow(UUID categoryId) {
        if (categoryId == null) {
            throw new BadRequestException("Category ID must not be null");
        }
        return categoryRepository.findByIdAndDeletedAtIsNull(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
    }

    private Category lockNonDeletedOrThrow(UUID categoryId) {
        if (categoryId == null) {
            throw new BadRequestException("Category ID must not be null");
        }
        return categoryRepository.findByIdAndDeletedAtIsNullForUpdate(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
    }

    private void assertUniqueForCreate(String code, String name, String slug) {
        if (categoryRepository.existsByCodeIgnoreCaseAndDeletedAtIsNull(code)) {
            throw new DuplicateResourceException("CATEGORY_CODE_ALREADY_EXISTS", "Category code already exists");
        }
        if (categoryRepository.existsByNameIgnoreCaseAndDeletedAtIsNull(name)) {
            throw new DuplicateResourceException("CATEGORY_NAME_ALREADY_EXISTS", "Category name already exists");
        }
        if (categoryRepository.existsBySlugIgnoreCaseAndDeletedAtIsNull(slug)) {
            throw new DuplicateResourceException("CATEGORY_SLUG_ALREADY_EXISTS", "Category slug already exists");
        }
    }

    private void assertUniqueForUpdate(UUID categoryId, String code, String name, String slug) {
        if (categoryRepository.existsByCodeIgnoreCaseAndDeletedAtIsNullAndIdNot(code, categoryId)) {
            throw new DuplicateResourceException("CATEGORY_CODE_ALREADY_EXISTS", "Category code already exists");
        }
        if (categoryRepository.existsByNameIgnoreCaseAndDeletedAtIsNullAndIdNot(name, categoryId)) {
            throw new DuplicateResourceException("CATEGORY_NAME_ALREADY_EXISTS", "Category name already exists");
        }
        if (categoryRepository.existsBySlugIgnoreCaseAndDeletedAtIsNullAndIdNot(slug, categoryId)) {
            throw new DuplicateResourceException("CATEGORY_SLUG_ALREADY_EXISTS", "Category slug already exists");
        }
    }

    private Category persistCategory(Category category) {
        try {
            return categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException ex) {
            String constraint = PostgresConstraintUtils.findUniqueConstraintViolationName(ex).orElse("");
            switch (constraint) {
                case "uq_categories_code_active" -> throw new DuplicateResourceException(
                        "CATEGORY_CODE_ALREADY_EXISTS", "Category code already exists");
                case "uq_categories_name_active" -> throw new DuplicateResourceException(
                        "CATEGORY_NAME_ALREADY_EXISTS", "Category name already exists");
                case "uq_categories_slug_active" -> throw new DuplicateResourceException(
                        "CATEGORY_SLUG_ALREADY_EXISTS", "Category slug already exists");
                default -> throw ex;
            }
        }
    }

    private String normalizeAndValidateCode(String rawCode) {
        String code = NormalizationUtils.normalizeCode(rawCode);
        if (code == null) {
            throw new BadRequestException("Category code must not be blank");
        }
        if (code.length() > 50) {
            throw new BadRequestException("Category code must not exceed 50 characters");
        }
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new BadRequestException(
                    "CATEGORY_CODE_INVALID",
                    "Category code may only contain letters, digits, underscores, and hyphens"
            );
        }
        return code;
    }

    private String normalizeAndValidateName(String rawName) {
        String name = NormalizationUtils.collapseWhitespace(rawName);
        if (name == null) {
            throw new BadRequestException("Category name must not be blank");
        }
        if (name.length() > 100) {
            throw new BadRequestException("Category name must not exceed 100 characters");
        }
        return NormalizationUtils.rejectHtmlMarkup(name, "name");
    }

    private String resolveAndValidateSlug(String rawSlug, String normalizedName) {
        String trimmedSlug = NormalizationUtils.trimToNull(rawSlug);
        String resolved;
        if (trimmedSlug == null) {
            resolved = NormalizationUtils.generateSlug(normalizedName);
            if (resolved == null) {
                throw new BadRequestException(
                        "CATEGORY_SLUG_INVALID",
                        "Unable to derive a valid slug from category name"
                );
            }
        } else {
            resolved = trimmedSlug.toLowerCase(Locale.ROOT);
            if (!SLUG_PATTERN.matcher(resolved).matches()) {
                throw new BadRequestException(
                        "CATEGORY_SLUG_INVALID",
                        "Category slug must be lowercase kebab-case alphanumeric"
                );
            }
        }
        if (resolved.length() > 120) {
            throw new BadRequestException("Category slug must not exceed 120 characters");
        }
        return resolved;
    }

    private String normalizeLookupSlug(String rawSlug) {
        String trimmed = NormalizationUtils.trimToNull(rawSlug);
        if (trimmed == null) {
            throw new BadRequestException("Category slug must not be blank");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    private int resolveSortOrder(Integer sortOrder) {
        int value = sortOrder == null ? 0 : sortOrder;
        if (value < 0) {
            throw new BadRequestException("Sort order must be greater than or equal to 0");
        }
        return value;
    }

    private Pageable normalizePageable(Pageable pageable, Sort defaultSort) {
        return PaginationUtils.normalizePageable(pageable, defaultSort, ALLOWED_SORT_FIELDS, "category");
    }

    @Override
    @Transactional(readOnly = true)
    public CategoryDashboardStatistics getAdminCategoryStatistics() {
        CategoryRepository.CategoryAggregateCountsProjection counts = categoryRepository.fetchDashboardAggregateCounts();
        return new CategoryDashboardStatistics(
                counts.getTotalCount(),
                counts.getActiveCount(),
                counts.getInactiveCount()
        );
    }
}
