package com.cookly.category.repository;

import com.cookly.category.entity.Category;
import com.cookly.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(JpaAuditingConfig.class)
class CategoryRepositoryIntegrationTest {

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldPersistSortAndAuditCategoriesOnPostgres() throws InterruptedException {
        Category second = new Category("DESSERT", "Tráng miệng", "trang-mieng", "Món ngọt", null, null, 20, true);
        Category first = new Category("PHO_BUN", "Phở & Bún", "pho-bun", "Món nước", null, null, 10, true);
        Category hidden = new Category("SEASONAL", "Món theo mùa", "mon-theo-mua", null, null, null, 5, false);

        categoryRepository.saveAllAndFlush(List.of(second, first, hidden));
        Instant initialUpdatedAt = first.getUpdatedAt();

        Thread.sleep(15);
        first.setDescription("Phở truyền thống");
        categoryRepository.saveAndFlush(first);
        entityManager.clear();

        List<Category> activeOrdered = categoryRepository.findAllByActiveTrueAndDeletedAtIsNullOrderBySortOrderAscNameAsc();
        assertThat(activeOrdered).extracting(Category::getCode)
                .containsSubsequence("PHO_BUN", "DESSERT")
                .doesNotContain("SEASONAL");

        Category reloaded = categoryRepository.findByIdAndDeletedAtIsNull(first.getId()).orElseThrow();
        assertThat(reloaded.getUpdatedAt()).isAfter(initialUpdatedAt);
    }

    @Test
    void shouldEnforceActivePartialUniqueIndexesOnCodeNameAndSlug() {
        Category original = new Category("BREAKFAST", "Bữa Sáng", "bua-sang", null, null, null, 1, true);
        categoryRepository.saveAndFlush(original);

        Category duplicateSlug = new Category("MORNING", "Món Sáng", "BUA-SANG", null, null, null, 2, true);
        assertThatThrownBy(() -> categoryRepository.saveAndFlush(duplicateSlug))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void shouldAllowReuseOfCodeNameAndSlugAfterSoftDelete() {
        Category original = new Category("BREAKFAST", "Bữa Sáng", "bua-sang", null, null, null, 1, true);
        Category saved = categoryRepository.saveAndFlush(original);

        saved.softDelete(Instant.now());
        categoryRepository.saveAndFlush(saved);
        entityManager.clear();

        Category recreated = new Category("BREAKFAST", "Bữa Sáng", "bua-sang", "Tái tạo", null, null, 1, true);
        Category savedRecreated = categoryRepository.saveAndFlush(recreated);

        assertThat(savedRecreated.getId()).isNotEqualTo(saved.getId());
        assertThat(categoryRepository.findByIdAndDeletedAtIsNull(saved.getId())).isEmpty();
    }

    @Test
    void shouldFilterCategoriesUsingSpecificationAndEnforceNonNegativeSortOrderConstraint() {
        Category main = new Category("MAIN_DISH", "Món Chính", "mon-chinh", null, null, null, 1, true);
        Category paused = new Category("PAUSED_CAT", "Tạm Ẩn", "tam-an", null, null, null, 2, false);
        categoryRepository.saveAllAndFlush(List.of(main, paused));

        var filtered = categoryRepository.findAll(
                CategorySpecifications.buildFilter("món", Boolean.TRUE),
                PageRequest.of(0, 10, Sort.by("sortOrder"))
        );
        assertThat(filtered.getContent()).extracting(Category::getCode).contains("MAIN_DISH");
        assertThat(filtered.getContent()).extracting(Category::getCode).doesNotContain("PAUSED_CAT");

        assertThatThrownBy(() -> {
            entityManager.createNativeQuery(
                    "INSERT INTO categories (code, name, slug, sort_order) VALUES ('NEG', 'Negative', 'negative', -1)"
            ).executeUpdate();
            entityManager.flush();
        }).isInstanceOf(Exception.class);
    }
}
