package com.cookly.recipe.entity;

import com.cookly.category.entity.Category;
import com.cookly.common.entity.BaseEntity;
import com.cookly.user.entity.User;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Recipe aggregate root mapped strictly to PostgreSQL {@code recipes} table (V3).
 */
@Entity
@Table(name = "recipes")
public class Recipe extends BaseEntity {

    @Column(name = "recipe_code", nullable = false, length = 64)
    private String recipeCode;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "slug", nullable = false, length = 220)
    private String slug;

    @Column(name = "summary", length = 500)
    private String summary;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    @Enumerated(EnumType.STRING)
    @Column(name = "difficulty", nullable = false, length = 20)
    private RecipeDifficulty difficulty;

    @Column(name = "prep_time_minutes", nullable = false)
    private int prepTimeMinutes;

    @Column(name = "cook_time_minutes", nullable = false)
    private int cookTimeMinutes;

    @Column(name = "servings", nullable = false)
    private int servings;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private RecipeStatus status = RecipeStatus.DRAFT;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 25)
    private RecipeSourceType sourceType = RecipeSourceType.MANUAL;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private User reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<RecipeIngredient> recipeIngredients = new ArrayList<>();

    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("stepNumber ASC")
    private List<CookingStep> cookingSteps = new ArrayList<>();

    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sortOrder ASC")
    private List<RecipeImage> recipeImages = new ArrayList<>();

    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    private Set<RecipeTag> recipeTags = new LinkedHashSet<>();

    protected Recipe() {
    }

    public Recipe(
            String recipeCode,
            String title,
            String slug,
            Category category,
            User author,
            RecipeDifficulty difficulty,
            int prepTimeMinutes,
            int cookTimeMinutes,
            int servings,
            RecipeSourceType sourceType
    ) {
        this.recipeCode = Objects.requireNonNull(recipeCode, "recipeCode must not be null");
        this.title = Objects.requireNonNull(title, "title must not be null");
        this.slug = Objects.requireNonNull(slug, "slug must not be null");
        this.category = Objects.requireNonNull(category, "category must not be null");
        this.author = Objects.requireNonNull(author, "author must not be null");
        this.difficulty = Objects.requireNonNull(difficulty, "difficulty must not be null");
        setPrepTimeMinutes(prepTimeMinutes);
        setCookTimeMinutes(cookTimeMinutes);
        setServings(servings);
        this.status = RecipeStatus.DRAFT;
        this.sourceType = sourceType != null ? sourceType : RecipeSourceType.MANUAL;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isPublished() {
        return deletedAt == null && status == RecipeStatus.PUBLISHED;
    }

    public void softDelete(Instant deletedAt) {
        if (this.deletedAt == null) {
            this.deletedAt = Objects.requireNonNull(deletedAt, "deletedAt must not be null");
        }
    }

    public void restoreFromSoftDelete() {
        this.deletedAt = null;
        this.archivedAt = null;
        this.status = RecipeStatus.DRAFT;
        this.publishedAt = null;
        this.reviewedBy = null;
        this.reviewedAt = null;
        this.rejectionReason = null;
    }

    public void addIngredient(RecipeIngredient ingredient) {
        Objects.requireNonNull(ingredient, "ingredient must not be null");
        if (!recipeIngredients.contains(ingredient)) {
            recipeIngredients.add(ingredient);
        }
        ingredient.setRecipe(this);
    }

    public void removeIngredient(RecipeIngredient ingredient) {
        Objects.requireNonNull(ingredient, "ingredient must not be null");
        if (recipeIngredients.remove(ingredient)) {
            ingredient.setRecipe(null);
        }
    }

    public void addCookingStep(CookingStep step) {
        Objects.requireNonNull(step, "step must not be null");
        if (!cookingSteps.contains(step)) {
            cookingSteps.add(step);
        }
        step.setRecipe(this);
    }

    public void removeCookingStep(CookingStep step) {
        Objects.requireNonNull(step, "step must not be null");
        if (cookingSteps.remove(step)) {
            step.setRecipe(null);
        }
    }

    public void addImage(RecipeImage image) {
        Objects.requireNonNull(image, "image must not be null");
        if (image.getImageType() == RecipeImageType.STEP) {
            CookingStep step = image.getCookingStep();
            if (step == null) {
                throw new IllegalArgumentException("STEP image must reference a cookingStep");
            }
            if (!Objects.equals(step.getRecipe(), this)) {
                throw new IllegalArgumentException("STEP image cookingStep must belong to the same recipe");
            }
        } else if (image.getCookingStep() != null) {
            throw new IllegalArgumentException("COVER or GALLERY image must not reference a cookingStep");
        }
        if (!recipeImages.contains(image)) {
            recipeImages.add(image);
        }
        image.setRecipe(this);
    }

    public void removeImage(RecipeImage image) {
        Objects.requireNonNull(image, "image must not be null");
        if (recipeImages.remove(image)) {
            image.setRecipe(null);
        }
    }

    public RecipeTag addTag(Tag tag) {
        Objects.requireNonNull(tag, "tag must not be null");
        for (RecipeTag existing : recipeTags) {
            if (Objects.equals(existing.getTag(), tag)) {
                return existing;
            }
        }
        RecipeTag recipeTag = new RecipeTag(this, tag);
        recipeTags.add(recipeTag);
        return recipeTag;
    }

    public void removeTag(Tag tag) {
        Objects.requireNonNull(tag, "tag must not be null");
        recipeTags.removeIf(existing -> Objects.equals(existing.getTag(), tag));
    }

    public String getRecipeCode() {
        return recipeCode;
    }

    public void setRecipeCode(String recipeCode) {
        this.recipeCode = Objects.requireNonNull(recipeCode, "recipeCode must not be null");
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = Objects.requireNonNull(title, "title must not be null");
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = Objects.requireNonNull(slug, "slug must not be null");
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Category getCategory() {
        return category;
    }

    public void setCategory(Category category) {
        this.category = Objects.requireNonNull(category, "category must not be null");
    }

    public User getAuthor() {
        return author;
    }

    public void setAuthor(User author) {
        this.author = Objects.requireNonNull(author, "author must not be null");
    }

    public RecipeDifficulty getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(RecipeDifficulty difficulty) {
        this.difficulty = Objects.requireNonNull(difficulty, "difficulty must not be null");
    }

    public int getPrepTimeMinutes() {
        return prepTimeMinutes;
    }

    public void setPrepTimeMinutes(int prepTimeMinutes) {
        if (prepTimeMinutes < 0) {
            throw new IllegalArgumentException("prepTimeMinutes must not be negative");
        }
        this.prepTimeMinutes = prepTimeMinutes;
    }

    public int getCookTimeMinutes() {
        return cookTimeMinutes;
    }

    public void setCookTimeMinutes(int cookTimeMinutes) {
        if (cookTimeMinutes < 0) {
            throw new IllegalArgumentException("cookTimeMinutes must not be negative");
        }
        this.cookTimeMinutes = cookTimeMinutes;
    }

    public int getServings() {
        return servings;
    }

    public void setServings(int servings) {
        if (servings <= 0) {
            throw new IllegalArgumentException("servings must be positive");
        }
        this.servings = servings;
    }

    public RecipeStatus getStatus() {
        return status;
    }

    public void setStatus(RecipeStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public RecipeSourceType getSourceType() {
        return sourceType;
    }

    public void setSourceType(RecipeSourceType sourceType) {
        this.sourceType = Objects.requireNonNull(sourceType, "sourceType must not be null");
    }

    public User getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(User reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public Instant getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Instant reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public void setRejectionReason(String rejectionReason) {
        this.rejectionReason = rejectionReason;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(Instant archivedAt) {
        this.archivedAt = archivedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public long getVersion() {
        return version;
    }

    public List<RecipeIngredient> getRecipeIngredients() {
        return recipeIngredients;
    }

    public List<CookingStep> getCookingSteps() {
        return cookingSteps;
    }

    public List<RecipeImage> getRecipeImages() {
        return recipeImages;
    }

    public Set<RecipeTag> getRecipeTags() {
        return recipeTags;
    }

    @Override
    public String toString() {
        return "Recipe{"
                + "id=" + getId()
                + ", recipeCode='" + recipeCode + '\''
                + ", slug='" + slug + '\''
                + ", status=" + status
                + '}';
    }
}
