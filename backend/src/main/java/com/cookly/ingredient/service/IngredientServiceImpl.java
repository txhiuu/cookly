package com.cookly.ingredient.service;

import com.cookly.ingredient.dto.IngredientDashboardStatistics;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.common.util.PaginationUtils;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.dto.UpdateIngredientRequest;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.entity.IngredientGroup;
import com.cookly.ingredient.entity.IngredientTerm;
import com.cookly.ingredient.entity.IngredientTermType;
import com.cookly.ingredient.mapper.IngredientMapper;
import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.ingredient.repository.IngredientSpecifications;
import com.cookly.ingredient.repository.IngredientTermRepository;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.service.MediaAssetBindingService;
import com.cookly.media.service.ResolvedCatalogImage;
import jakarta.persistence.criteria.Subquery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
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
public class IngredientServiceImpl implements IngredientService {

    private static final double DEFAULT_TRGM_MIN_SIMILARITY = 0.2d;
    private static final double DISABLED_TRGM_SIMILARITY = 1.1d;
    private static final int MIN_SEARCH_KEYWORD_LENGTH = 2;
    private static final int MAX_SEARCH_KEYWORD_LENGTH = 100;
    private static final int MIN_FUZZY_TRIGRAM_LENGTH = 3;
    private static final int MAX_ALLOWED_UNITS = 30;
    private static final int MAX_ALIASES = 30;
    private static final int MIN_ALIAS_LENGTH = 2;
    private static final int MAX_ALIAS_LENGTH = 120;
    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_-]*$");
    private static final Pattern GROUP_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9_]*$");
    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("name"));
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "name", "code", "ingredientGroup", "active", "createdAt", "updatedAt"
    );

    private final IngredientRepository ingredientRepository;
    private final IngredientTermRepository ingredientTermRepository;
    private final IngredientMapper ingredientMapper;
    private final Clock clock;
    private final List<IngredientDeletionGuard> deletionGuards;
    private final MediaAssetBindingService mediaAssetBindingService;

    public IngredientServiceImpl(
            IngredientRepository ingredientRepository,
            IngredientMapper ingredientMapper,
            Clock clock
    ) {
        this(ingredientRepository, null, ingredientMapper, clock, List.of(), null);
    }

    public IngredientServiceImpl(
            IngredientRepository ingredientRepository,
            IngredientMapper ingredientMapper,
            Clock clock,
            List<IngredientDeletionGuard> deletionGuards
    ) {
        this(ingredientRepository, null, ingredientMapper, clock, deletionGuards, null);
    }

    public IngredientServiceImpl(
            IngredientRepository ingredientRepository,
            IngredientMapper ingredientMapper,
            Clock clock,
            List<IngredientDeletionGuard> deletionGuards,
            MediaAssetBindingService mediaAssetBindingService
    ) {
        this(ingredientRepository, null, ingredientMapper, clock, deletionGuards, mediaAssetBindingService);
    }

    @Autowired
    public IngredientServiceImpl(
            IngredientRepository ingredientRepository,
            IngredientTermRepository ingredientTermRepository,
            IngredientMapper ingredientMapper,
            Clock clock,
            List<IngredientDeletionGuard> deletionGuards,
            MediaAssetBindingService mediaAssetBindingService
    ) {
        this.ingredientRepository = Objects.requireNonNull(ingredientRepository, "ingredientRepository must not be null");
        this.ingredientTermRepository = ingredientTermRepository;
        this.ingredientMapper = Objects.requireNonNull(ingredientMapper, "ingredientMapper must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.deletionGuards = deletionGuards == null ? List.of() : List.copyOf(deletionGuards);
        this.mediaAssetBindingService = mediaAssetBindingService;
    }

    @Override
    @Transactional
    public IngredientResponse create(CreateIngredientRequest request) {
        return create(null, request);
    }

    @Override
    @Transactional
    public IngredientResponse create(UUID adminActorId, CreateIngredientRequest request) {
        Objects.requireNonNull(request, "CreateIngredientRequest must not be null");

        String normalizedCode = normalizeAndValidateCode(request.code());
        String displayName = normalizeAndValidateName(request.name());
        String normalizedName = deriveNormalizedNameOrThrow(displayName);
        String group = normalizeGroupOrDefault(request.ingredientGroup());
        String defaultUnit = normalizeAndValidateUnit(request.defaultUnit(), "defaultUnit");
        List<String> allowedUnits = normalizeAllowedUnits(defaultUnit, request.allowedUnits());
        String rawImageUrl = NormalizationUtils.normalizeHttpUrl(request.imageUrl(), "imageUrl");
        String rawImagePublicId = NormalizationUtils.trimToNull(request.imagePublicId(), 255, "imagePublicId");
        boolean active = request.active() == null || request.active();
        Map<String, String> desiredAliases = normalizeAliases(request.aliases(), normalizedName);

        assertUniqueForCreate(normalizedCode, normalizedName, desiredAliases.keySet());

        ResolvedCatalogImage resolvedImage = mediaAssetBindingService != null
                ? mediaAssetBindingService.resolveCatalogImageForCreate(
                        adminActorId,
                        true,
                        MediaAssetScope.INGREDIENT_IMAGE,
                        rawImagePublicId,
                        rawImageUrl
                )
                : new ResolvedCatalogImage(rawImagePublicId, rawImageUrl);

        Ingredient ingredient = new Ingredient(
                normalizedCode,
                displayName,
                normalizedName,
                group,
                defaultUnit,
                allowedUnits,
                resolvedImage.imageUrl(),
                resolvedImage.publicId(),
                active
        );
        Ingredient saved = persistIngredient(ingredient);
        List<String> persistedAliases = syncIngredientTermsOnCreate(saved, displayName, normalizedName, desiredAliases);
        return ingredientMapper.toResponse(saved, persistedAliases);
    }

    @Override
    @Transactional
    public IngredientResponse update(UUID ingredientId, UpdateIngredientRequest request) {
        return update(null, ingredientId, request);
    }

    @Override
    @Transactional
    public IngredientResponse update(UUID adminActorId, UUID ingredientId, UpdateIngredientRequest request) {
        Objects.requireNonNull(request, "UpdateIngredientRequest must not be null");
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));

        String normalizedCode = normalizeAndValidateCode(request.code());
        String displayName = normalizeAndValidateName(request.name());
        String normalizedName = deriveNormalizedNameOrThrow(displayName);
        String group = normalizeGroupOrDefault(request.ingredientGroup());
        String defaultUnit = normalizeAndValidateUnit(request.defaultUnit(), "defaultUnit");
        List<String> allowedUnits = normalizeAllowedUnits(defaultUnit, request.allowedUnits());
        String rawImageUrl = NormalizationUtils.normalizeHttpUrl(request.imageUrl(), "imageUrl");
        String rawImagePublicId = NormalizationUtils.trimToNull(request.imagePublicId(), 255, "imagePublicId");
        boolean active = request.active() != null ? request.active() : ingredient.isActive();
        Map<String, String> desiredAliases = normalizeAliases(request.aliases(), normalizedName);

        assertUniqueForUpdate(ingredient.getId(), normalizedCode, normalizedName, desiredAliases.keySet());

        String previousPublicId = NormalizationUtils.trimToNull(ingredient.getImagePublicId());
        ResolvedCatalogImage resolvedImage = mediaAssetBindingService != null
                ? mediaAssetBindingService.resolveCatalogImageForUpdate(
                        adminActorId,
                        true,
                        MediaAssetScope.INGREDIENT_IMAGE,
                        previousPublicId,
                        ingredient.getImageUrl(),
                        rawImagePublicId,
                        rawImageUrl
                )
                : new ResolvedCatalogImage(rawImagePublicId, rawImageUrl);

        ingredient.setCode(normalizedCode);
        ingredient.setName(displayName);
        ingredient.setNormalizedName(normalizedName);
        ingredient.setIngredientGroup(group);
        ingredient.setDefaultUnit(defaultUnit);
        ingredient.setAllowedUnits(allowedUnits);
        ingredient.setImageUrl(resolvedImage.imageUrl());
        ingredient.setImagePublicId(resolvedImage.publicId());
        ingredient.setActive(active);

        Ingredient saved = persistIngredient(ingredient);
        List<String> persistedAliases = syncIngredientTermsOnUpdate(saved, displayName, normalizedName, desiredAliases);
        if (mediaAssetBindingService != null
                && previousPublicId != null
                && !Objects.equals(previousPublicId, saved.getImagePublicId())) {
            mediaAssetBindingService.releaseRemovedAssets(List.of(previousPublicId));
        }
        return ingredientMapper.toResponse(saved, persistedAliases);
    }

    @Override
    @Transactional
    public IngredientResponse updateStatus(UUID ingredientId, boolean active) {
        Ingredient ingredient = findNonDeletedOrThrow(ingredientId);
        ingredient.setActive(active);
        Ingredient saved = persistIngredient(ingredient);
        return ingredientMapper.toResponse(saved, loadAliasesForIngredient(saved.getId()));
    }

    @Override
    @Transactional
    public void softDelete(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = ingredientRepository.findByIdAndDeletedAtIsNullForUpdate(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));
        for (IngredientDeletionGuard guard : deletionGuards) {
            guard.assertCanSoftDelete(ingredient.getId());
        }
        var deletedAt = clock.instant();
        ingredient.softDelete(deletedAt);
        ingredientRepository.saveAndFlush(ingredient);
        if (ingredientTermRepository != null) {
            ingredientTermRepository.softDeleteAllActiveByIngredientId(ingredient.getId(), deletedAt);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public IngredientResponse getById(UUID ingredientId) {
        Ingredient ingredient = findNonDeletedOrThrow(ingredientId);
        return ingredientMapper.toResponse(ingredient, loadAliasesForIngredient(ingredient.getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<IngredientSummaryResponse> searchActiveIngredients(
            String keyword,
            String ingredientGroup,
            Pageable pageable
    ) {
        Page<Ingredient> page = executeSearch(keyword, ingredientGroup, Boolean.TRUE, true, pageable);
        return mapSummaryPage(page);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<IngredientResponse> searchIngredients(
            String keyword,
            String ingredientGroup,
            Boolean active,
            Pageable pageable
    ) {
        boolean activeOnly = Boolean.TRUE.equals(active);
        if (keyword != null && !keyword.isBlank() && Boolean.FALSE.equals(active)) {
            // Admin filtering explicitly for inactive rows with keyword uses Specification in memory-safe SQL
            // because searchByKeywordTrgm applies activeOnly OR all non-deleted rows.
            Pageable sortedPageable = PaginationUtils.normalizePageable(
                    pageable, DEFAULT_SORT, ALLOWED_SORT_FIELDS, "ingredient");
            String normalizedGroup = normalizeOptionalGroupFilter(ingredientGroup);
            return mapResponsePage(executeKeywordFilteredInactiveOnly(keyword, normalizedGroup, sortedPageable));
        }
        return mapResponsePage(executeSearch(keyword, ingredientGroup, active, activeOnly, pageable));
    }

    @Override
    @Transactional(readOnly = true)
    public Ingredient requireUsableIngredient(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = findNonDeletedOrThrow(ingredientId);
        if (!ingredient.isActive()) {
            throw new BadRequestException("INGREDIENT_INACTIVE", "Ingredient is currently inactive");
        }
        return ingredient;
    }

    @Override
    @Transactional
    public Ingredient requireUsableIngredientForReference(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        Ingredient ingredient = ingredientRepository.findByIdAndDeletedAtIsNullForShare(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));
        if (!ingredient.isActive()) {
            throw new BadRequestException("INGREDIENT_INACTIVE", "Ingredient is currently inactive");
        }
        return ingredient;
    }

    @Override
    @Transactional(readOnly = true)
    public Ingredient requireUsableIngredientByCode(String code) {
        String normalizedCode = NormalizationUtils.normalizeCode(code);
        if (normalizedCode == null) {
            throw new BadRequestException("Ingredient code must not be blank");
        }
        Ingredient ingredient = ingredientRepository.findByCodeIgnoreCaseAndDeletedAtIsNull(normalizedCode)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found for code: " + normalizedCode));
        if (!ingredient.isActive()) {
            throw new BadRequestException("INGREDIENT_INACTIVE", "Ingredient is currently inactive: " + normalizedCode);
        }
        return ingredient;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Ingredient> findUsableByCodes(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Map.of();
        }
        Set<String> upperCodes = new LinkedHashSet<>();
        for (String raw : codes) {
            String normalized = NormalizationUtils.normalizeCode(raw);
            if (normalized != null) {
                upperCodes.add(normalized);
            }
        }
        if (upperCodes.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllActiveByUpperCodes(upperCodes).stream()
                .collect(Collectors.toMap(
                        ingredient -> ingredient.getCode().toUpperCase(Locale.ROOT),
                        Function.identity()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Ingredient> findNonDeletedByCodes(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return Map.of();
        }
        Set<String> upperCodes = new LinkedHashSet<>();
        for (String raw : codes) {
            String normalized = NormalizationUtils.normalizeCode(raw);
            if (normalized != null) {
                upperCodes.add(normalized);
            }
        }
        if (upperCodes.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllNonDeletedByUpperCodes(upperCodes).stream()
                .collect(Collectors.toMap(
                        ingredient -> ingredient.getCode().toUpperCase(Locale.ROOT),
                        Function.identity()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, Ingredient> findUsableByIds(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        Set<UUID> validIds = ids.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (validIds.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllActiveByIds(validIds).stream()
                .collect(Collectors.toMap(Ingredient::getId, Function.identity()));
    }

    @Override
    @Transactional
    public Map<UUID, Ingredient> findUsableByIdsForReference(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        // Sort lexicographically to match PostgreSQL unsigned uuid ORDER BY id ASC lock acquisition order.
        List<UUID> sortedIds = ids.stream()
                .filter(Objects::nonNull)
                .distinct()
                .sorted(Comparator.comparing(UUID::toString))
                .toList();
        if (sortedIds.isEmpty()) {
            return Map.of();
        }
        return ingredientRepository.findAllActiveByIdsForShare(sortedIds).stream()
                .collect(Collectors.toMap(
                        Ingredient::getId,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private Page<Ingredient> executeSearch(
            String keyword,
            String ingredientGroup,
            Boolean activeFilter,
            boolean activeOnly,
            Pageable pageable
    ) {
        String normalizedGroup = normalizeOptionalGroupFilter(ingredientGroup);
        String trimmedKeyword = NormalizationUtils.collapseWhitespace(keyword);

        if (trimmedKeyword == null) {
            Pageable sortedPageable = PaginationUtils.normalizePageable(
                    pageable, DEFAULT_SORT, ALLOWED_SORT_FIELDS, "ingredient");
            return ingredientRepository.findAll(
                    IngredientSpecifications.buildFilter(normalizedGroup, activeFilter),
                    sortedPageable
            );
        }

        KeywordSearchInput searchInput = validateAndPrepareKeyword(trimmedKeyword);
        String groupFilterParam = normalizedGroup == null ? "" : normalizedGroup;
        // Disable pg_trgm similarity matching on 2-character Vietnamese words (e.g. "ga", "bo", "ot")
        // so exact substring matches still succeed without overly broad fuzzy matches.
        double effectiveMinSimilarity = searchInput.effectiveNameQuery().length() >= MIN_FUZZY_TRIGRAM_LENGTH
                ? DEFAULT_TRGM_MIN_SIMILARITY
                : DISABLED_TRGM_SIMILARITY;

        Pageable unsortedPageable = PaginationUtils.normalizeUnsortedPageable(pageable);
        return ingredientRepository.searchByKeywordTrgm(
                searchInput.effectiveNameQuery(),
                searchInput.escapedNameLike(),
                searchInput.rawLowerQuery(),
                searchInput.escapedCodeLike(),
                groupFilterParam,
                activeOnly,
                effectiveMinSimilarity,
                unsortedPageable
        );
    }

    private Page<Ingredient> executeKeywordFilteredInactiveOnly(
            String keyword,
            String normalizedGroup,
            Pageable pageable
    ) {
        String trimmedKeyword = NormalizationUtils.collapseWhitespace(keyword);
        KeywordSearchInput searchInput = validateAndPrepareKeyword(trimmedKeyword);
        String namePattern = "%" + searchInput.escapedNameLike() + "%";
        String codePattern = "%" + searchInput.escapedCodeLike() + "%";

        return ingredientRepository.findAll(
                IngredientSpecifications.buildFilter(normalizedGroup, Boolean.FALSE).and((root, query, cb) -> {
                    Subquery<UUID> aliasSubquery = query.subquery(UUID.class);
                    var termRoot = aliasSubquery.from(IngredientTerm.class);
                    aliasSubquery.select(termRoot.get("ingredient").get("id"));
                    aliasSubquery.where(
                            cb.equal(termRoot.get("ingredient").get("id"), root.get("id")),
                            cb.isNull(termRoot.get("deletedAt")),
                            cb.equal(termRoot.get("termType"), IngredientTermType.ALIAS),
                            cb.like(cb.lower(termRoot.get("normalizedTerm")), namePattern, '\\')
                    );
                    return cb.or(
                            cb.like(cb.lower(root.get("normalizedName")), namePattern, '\\'),
                            cb.like(cb.lower(root.get("code")), codePattern, '\\'),
                            cb.exists(aliasSubquery)
                    );
                }),
                pageable
        );
    }

    private KeywordSearchInput validateAndPrepareKeyword(String trimmedKeyword) {
        if (trimmedKeyword.length() < MIN_SEARCH_KEYWORD_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_SHORT",
                    "Search keyword must be at least " + MIN_SEARCH_KEYWORD_LENGTH + " characters"
            );
        }
        if (trimmedKeyword.length() > MAX_SEARCH_KEYWORD_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_LONG",
                    "Search keyword must not exceed " + MAX_SEARCH_KEYWORD_LENGTH + " characters"
            );
        }

        String rawLowerQuery = trimmedKeyword.toLowerCase(Locale.ROOT);
        String normalizedQuery = NormalizationUtils.normalizeSearchText(trimmedKeyword);
        if (normalizedQuery != null && normalizedQuery.length() < MIN_SEARCH_KEYWORD_LENGTH) {
            throw new BadRequestException(
                    "SEARCH_KEYWORD_TOO_SHORT",
                    "Search keyword must contain at least " + MIN_SEARCH_KEYWORD_LENGTH + " alphanumeric characters"
            );
        }
        String effectiveNameQuery = normalizedQuery != null ? normalizedQuery : rawLowerQuery;
        return new KeywordSearchInput(
                effectiveNameQuery,
                NormalizationUtils.escapeSqlLike(effectiveNameQuery),
                rawLowerQuery,
                NormalizationUtils.escapeSqlLike(rawLowerQuery)
        );
    }

    private record KeywordSearchInput(
            String effectiveNameQuery,
            String escapedNameLike,
            String rawLowerQuery,
            String escapedCodeLike
    ) {
    }

    private Ingredient findNonDeletedOrThrow(UUID ingredientId) {
        if (ingredientId == null) {
            throw new BadRequestException("Ingredient ID must not be null");
        }
        return ingredientRepository.findByIdAndDeletedAtIsNull(ingredientId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingredient not found"));
    }

    private void assertUniqueForCreate(
            String code,
            String normalizedName,
            Collection<String> normalizedAliases
    ) {
        if (ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNull(code)) {
            throw new DuplicateResourceException("INGREDIENT_CODE_ALREADY_EXISTS", "Ingredient code already exists");
        }
        if (ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNull(normalizedName)
                || (ingredientTermRepository != null
                && ingredientTermRepository.existsActiveByNormalizedTerm(normalizedName))) {
            throw new DuplicateResourceException(
                    "INGREDIENT_NAME_ALREADY_EXISTS",
                    "An active ingredient or alias with the same normalized name already exists"
            );
        }
        if (ingredientTermRepository != null
                && normalizedAliases != null
                && !normalizedAliases.isEmpty()
                && ingredientTermRepository.existsActiveByLowerNormalizedTermIn(normalizedAliases)) {
            throw new DuplicateResourceException(
                    "INGREDIENT_ALIAS_CONFLICT",
                    "One or more aliases conflict with an existing active ingredient name or alias"
            );
        }
    }

    private void assertUniqueForUpdate(
            UUID ingredientId,
            String code,
            String normalizedName,
            Collection<String> normalizedAliases
    ) {
        if (ingredientRepository.existsByCodeIgnoreCaseAndDeletedAtIsNullAndIdNot(code, ingredientId)) {
            throw new DuplicateResourceException("INGREDIENT_CODE_ALREADY_EXISTS", "Ingredient code already exists");
        }
        if (ingredientRepository.existsByNormalizedNameIgnoreCaseAndDeletedAtIsNullAndIdNot(normalizedName, ingredientId)
                || (ingredientTermRepository != null
                && ingredientTermRepository.existsActiveByNormalizedTermAndIngredientIdNot(normalizedName, ingredientId))) {
            throw new DuplicateResourceException(
                    "INGREDIENT_NAME_ALREADY_EXISTS",
                    "An active ingredient or alias with the same normalized name already exists"
            );
        }
        if (ingredientTermRepository != null
                && normalizedAliases != null
                && !normalizedAliases.isEmpty()
                && ingredientTermRepository.existsActiveByLowerNormalizedTermInAndIngredientIdNot(normalizedAliases, ingredientId)) {
            throw new DuplicateResourceException(
                    "INGREDIENT_ALIAS_CONFLICT",
                    "One or more aliases conflict with an existing active ingredient name or alias"
            );
        }
    }

    private Ingredient persistIngredient(Ingredient ingredient) {
        try {
            return ingredientRepository.saveAndFlush(ingredient);
        } catch (DataIntegrityViolationException ex) {
            String constraint = PostgresConstraintUtils.findUniqueConstraintViolationName(ex).orElse("");
            switch (constraint) {
                case "uq_ingredients_code_active" -> throw new DuplicateResourceException(
                        "INGREDIENT_CODE_ALREADY_EXISTS", "Ingredient code already exists");
                case "uq_ingredients_normalized_name_active" -> throw new DuplicateResourceException(
                        "INGREDIENT_NAME_ALREADY_EXISTS",
                        "An active ingredient with the same normalized name already exists");
                default -> throw ex;
            }
        }
    }

    private List<String> syncIngredientTermsOnCreate(
            Ingredient savedIngredient,
            String displayName,
            String normalizedName,
            Map<String, String> desiredAliases
    ) {
        if (ingredientTermRepository == null) {
            return List.copyOf(desiredAliases.values());
        }
        saveAndFlushTerm(
                new IngredientTerm(savedIngredient, IngredientTermType.CANONICAL, displayName, normalizedName),
                "INGREDIENT_NAME_ALREADY_EXISTS",
                "An active ingredient or alias with the same normalized name already exists"
        );
        if (desiredAliases.isEmpty()) {
            return List.of();
        }
        List<IngredientTerm> aliasEntities = new ArrayList<>(desiredAliases.size());
        for (Map.Entry<String, String> entry : desiredAliases.entrySet()) {
            aliasEntities.add(new IngredientTerm(
                    savedIngredient,
                    IngredientTermType.ALIAS,
                    entry.getValue(),
                    entry.getKey()
            ));
        }
        saveAllAndFlushTerms(
                aliasEntities,
                "INGREDIENT_ALIAS_CONFLICT",
                "One or more aliases conflict with an existing active ingredient name or alias"
        );
        return desiredAliases.values().stream()
                .sorted(String::compareTo)
                .toList();
    }

    private List<String> syncIngredientTermsOnUpdate(
            Ingredient savedIngredient,
            String displayName,
            String normalizedName,
            Map<String, String> desiredAliases
    ) {
        if (ingredientTermRepository == null) {
            return List.copyOf(desiredAliases.values());
        }
        List<IngredientTerm> existingTerms = ingredientTermRepository.findAllActiveByIngredientId(savedIngredient.getId());
        IngredientTerm canonicalTerm = null;
        Map<String, IngredientTerm> activeAliasByNormalized = new LinkedHashMap<>();
        List<IngredientTerm> aliasesToSoftDelete = new ArrayList<>();
        var deletedAt = clock.instant();

        for (IngredientTerm term : existingTerms) {
            if (term.getTermType() == IngredientTermType.CANONICAL && canonicalTerm == null) {
                canonicalTerm = term;
            } else if (term.getTermType() == IngredientTermType.ALIAS) {
                String norm = term.getNormalizedTerm().toLowerCase(Locale.ROOT);
                // Release aliases that were removed OR promoted to this ingredient's own CANONICAL term.
                if (!desiredAliases.containsKey(norm) || norm.equals(normalizedName)) {
                    term.softDelete(deletedAt);
                    aliasesToSoftDelete.add(term);
                } else {
                    activeAliasByNormalized.put(norm, term);
                }
            }
        }

        if (!aliasesToSoftDelete.isEmpty()) {
            ingredientTermRepository.saveAllAndFlush(aliasesToSoftDelete);
        }

        if (canonicalTerm == null) {
            canonicalTerm = new IngredientTerm(savedIngredient, IngredientTermType.CANONICAL, displayName, normalizedName);
        } else {
            canonicalTerm.setDisplayTerm(displayName);
            canonicalTerm.setNormalizedTerm(normalizedName);
        }
        saveAndFlushTerm(
                canonicalTerm,
                "INGREDIENT_NAME_ALREADY_EXISTS",
                "An active ingredient or alias with the same normalized name already exists"
        );

        List<IngredientTerm> aliasesToPersist = new ArrayList<>();
        for (Map.Entry<String, String> entry : desiredAliases.entrySet()) {
            IngredientTerm retained = activeAliasByNormalized.get(entry.getKey());
            if (retained != null) {
                if (!retained.getDisplayTerm().equals(entry.getValue())) {
                    retained.setDisplayTerm(entry.getValue());
                    aliasesToPersist.add(retained);
                }
            } else {
                aliasesToPersist.add(new IngredientTerm(
                        savedIngredient,
                        IngredientTermType.ALIAS,
                        entry.getValue(),
                        entry.getKey()
                ));
            }
        }
        if (!aliasesToPersist.isEmpty()) {
            saveAllAndFlushTerms(
                    aliasesToPersist,
                    "INGREDIENT_ALIAS_CONFLICT",
                    "One or more aliases conflict with an existing active ingredient name or alias"
            );
        }
        return desiredAliases.values().stream()
                .sorted(String::compareTo)
                .toList();
    }

    private void saveAndFlushTerm(IngredientTerm term, String conflictErrorCode, String conflictMessage) {
        try {
            ingredientTermRepository.saveAndFlush(term);
        } catch (DataIntegrityViolationException ex) {
            mapTermConstraintConflictOrRethrow(ex, conflictErrorCode, conflictMessage);
        }
    }

    private void saveAllAndFlushTerms(List<IngredientTerm> terms, String conflictErrorCode, String conflictMessage) {
        try {
            ingredientTermRepository.saveAllAndFlush(terms);
        } catch (DataIntegrityViolationException ex) {
            mapTermConstraintConflictOrRethrow(ex, conflictErrorCode, conflictMessage);
        }
    }

    private static void mapTermConstraintConflictOrRethrow(
            DataIntegrityViolationException ex,
            String conflictErrorCode,
            String conflictMessage
    ) {
        String constraint = PostgresConstraintUtils.findUniqueConstraintViolationName(ex).orElse("");
        if ("uq_ingredient_terms_norm_active".equals(constraint)) {
            throw new DuplicateResourceException(conflictErrorCode, conflictMessage);
        }
        throw ex;
    }

    private Map<String, String> normalizeAliases(List<String> rawAliases, String ownCanonicalNormalizedName) {
        if (rawAliases == null || rawAliases.isEmpty()) {
            return Map.of();
        }
        if (rawAliases.size() > MAX_ALIASES) {
            throw new BadRequestException("Aliases list must not exceed " + MAX_ALIASES + " entries");
        }
        Map<String, String> deduplicated = new LinkedHashMap<>();
        for (String rawAlias : rawAliases) {
            String collapsed = NormalizationUtils.collapseWhitespace(rawAlias);
            if (collapsed == null) {
                throw new BadRequestException("INVALID_INGREDIENT_ALIAS", "Ingredient alias must not be blank");
            }
            if (collapsed.length() < MIN_ALIAS_LENGTH || collapsed.length() > MAX_ALIAS_LENGTH) {
                throw new BadRequestException(
                        "INVALID_INGREDIENT_ALIAS",
                        "Ingredient alias must be between " + MIN_ALIAS_LENGTH + " and " + MAX_ALIAS_LENGTH + " characters"
                );
            }
            NormalizationUtils.rejectHtmlMarkup(collapsed, "aliases");
            String normalizedAlias = NormalizationUtils.normalizeSearchText(collapsed);
            if (normalizedAlias == null || normalizedAlias.length() > MAX_ALIAS_LENGTH) {
                throw new BadRequestException(
                        "INVALID_INGREDIENT_ALIAS",
                        "Ingredient alias must contain valid alphanumeric text within " + MAX_ALIAS_LENGTH + " characters"
                );
            }
            if (!normalizedAlias.equals(ownCanonicalNormalizedName)) {
                deduplicated.putIfAbsent(normalizedAlias, collapsed);
            }
        }
        return deduplicated;
    }

    private List<String> loadAliasesForIngredient(UUID ingredientId) {
        if (ingredientTermRepository == null || ingredientId == null) {
            return List.of();
        }
        return ingredientTermRepository.findAllActiveAliasesByIngredientIdIn(List.of(ingredientId)).stream()
                .map(IngredientTerm::getDisplayTerm)
                .toList();
    }

    private Map<UUID, List<String>> loadAliasesByIngredientIds(Collection<Ingredient> ingredients) {
        if (ingredientTermRepository == null || ingredients == null || ingredients.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = ingredients.stream()
                .map(Ingredient::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<String>> result = new LinkedHashMap<>();
        for (IngredientTerm term : ingredientTermRepository.findAllActiveAliasesByIngredientIdIn(ids)) {
            result.computeIfAbsent(term.getIngredient().getId(), ignored -> new java.util.ArrayList<>())
                    .add(term.getDisplayTerm());
        }
        return result;
    }

    private Page<IngredientResponse> mapResponsePage(Page<Ingredient> page) {
        Map<UUID, List<String>> aliasesById = loadAliasesByIngredientIds(page.getContent());
        List<IngredientResponse> content = page.getContent().stream()
                .map(ing -> ingredientMapper.toResponse(ing, aliasesById.getOrDefault(ing.getId(), List.of())))
                .toList();
        return new PageImpl<>(content, page.getPageable(), page.getTotalElements());
    }

    private Page<IngredientSummaryResponse> mapSummaryPage(Page<Ingredient> page) {
        Map<UUID, List<String>> aliasesById = loadAliasesByIngredientIds(page.getContent());
        List<IngredientSummaryResponse> content = page.getContent().stream()
                .map(ing -> ingredientMapper.toSummaryResponse(ing, aliasesById.getOrDefault(ing.getId(), List.of())))
                .toList();
        return new PageImpl<>(content, page.getPageable(), page.getTotalElements());
    }

    private String normalizeAndValidateCode(String rawCode) {
        String code = NormalizationUtils.normalizeCode(rawCode);
        if (code == null) {
            throw new BadRequestException("Ingredient code must not be blank");
        }
        if (code.length() > 60) {
            throw new BadRequestException("Ingredient code must not exceed 60 characters");
        }
        if (!CODE_PATTERN.matcher(code).matches()) {
            throw new BadRequestException(
                    "INGREDIENT_CODE_INVALID",
                    "Ingredient code may only contain letters, digits, underscores, and hyphens"
            );
        }
        return code;
    }

    private String normalizeAndValidateName(String rawName) {
        String name = NormalizationUtils.collapseWhitespace(rawName);
        if (name == null) {
            throw new BadRequestException("Ingredient name must not be blank");
        }
        if (name.length() > 120) {
            throw new BadRequestException("Ingredient name must not exceed 120 characters");
        }
        return NormalizationUtils.rejectHtmlMarkup(name, "name");
    }

    private String deriveNormalizedNameOrThrow(String displayName) {
        String normalizedName = NormalizationUtils.normalizeSearchText(displayName);
        if (normalizedName == null || normalizedName.length() > 120) {
            throw new BadRequestException(
                    "INVALID_INGREDIENT_NAME",
                    "Ingredient name must contain valid alphanumeric text within 120 characters"
            );
        }
        return normalizedName;
    }

    private String normalizeGroupOrDefault(String rawGroup) {
        String normalized = normalizeGroupToken(rawGroup);
        return normalized != null ? normalized : IngredientGroup.OTHER.name();
    }

    private String normalizeOptionalGroupFilter(String rawGroup) {
        return normalizeGroupToken(rawGroup);
    }

    private String normalizeGroupToken(String rawGroup) {
        String trimmed = NormalizationUtils.trimToNull(rawGroup);
        if (trimmed == null) {
            return null;
        }
        String canonical = trimmed.replace('-', '_').toUpperCase(Locale.ROOT);
        if (canonical.length() > 60 || !GROUP_PATTERN.matcher(canonical).matches()) {
            throw new BadRequestException(
                    "INVALID_INGREDIENT_GROUP",
                    "Ingredient group may only contain letters, digits, underscores, and hyphens within 60 characters"
            );
        }
        return canonical;
    }

    private String normalizeAndValidateUnit(String rawUnit, String fieldName) {
        String unit = NormalizationUtils.collapseWhitespace(rawUnit);
        if (unit == null) {
            throw new BadRequestException(fieldName + " must not be blank");
        }
        if (unit.length() > 30) {
            throw new BadRequestException(fieldName + " must not exceed 30 characters");
        }
        return NormalizationUtils.rejectHtmlMarkup(unit, fieldName);
    }

    private List<String> normalizeAllowedUnits(String defaultUnit, List<String> rawAllowedUnits) {
        Map<String, String> deduplicated = new LinkedHashMap<>();
        // Always include defaultUnit first so recipes and shopping-list aggregation stay consistent.
        deduplicated.put(defaultUnit.toLowerCase(Locale.ROOT), defaultUnit);

        if (rawAllowedUnits != null) {
            for (String rawItem : rawAllowedUnits) {
                String unit = normalizeAndValidateUnit(rawItem, "allowedUnits entry");
                deduplicated.putIfAbsent(unit.toLowerCase(Locale.ROOT), unit);
                if (deduplicated.size() > MAX_ALLOWED_UNITS) {
                    throw new BadRequestException("Allowed units list must not exceed " + MAX_ALLOWED_UNITS + " entries");
                }
            }
        }
        return List.copyOf(deduplicated.values());
    }

    @Override
    @Transactional(readOnly = true)
    public IngredientDashboardStatistics getAdminIngredientStatistics() {
        IngredientRepository.IngredientAggregateCountsProjection counts =
                ingredientRepository.fetchDashboardAggregateCounts();
        return new IngredientDashboardStatistics(
                counts.getTotalCount(),
                counts.getActiveCount(),
                counts.getInactiveCount()
        );
    }
}
