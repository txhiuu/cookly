package com.cookly.recipe.entity;

import com.cookly.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.Objects;

/**
 * Sequential cooking step mapped strictly to PostgreSQL {@code cooking_steps} (V3).
 */
@Entity
@Table(name = "cooking_steps")
public class CookingStep extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id", nullable = false)
    private Recipe recipe;

    @Column(name = "step_number", nullable = false)
    private int stepNumber;

    @Column(name = "title", length = 150)
    private String title;

    @Column(name = "instruction", nullable = false, columnDefinition = "TEXT")
    private String instruction;

    @Column(name = "duration_seconds")
    private Integer durationSeconds;

    @Column(name = "tip", columnDefinition = "TEXT")
    private String tip;

    protected CookingStep() {
    }

    public CookingStep(
            Recipe recipe,
            int stepNumber,
            String title,
            String instruction,
            Integer durationSeconds,
            String tip
    ) {
        this.recipe = recipe;
        setStepNumber(stepNumber);
        this.title = title;
        this.instruction = Objects.requireNonNull(instruction, "instruction must not be null");
        setDurationSeconds(durationSeconds);
        this.tip = tip;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public void setRecipe(Recipe recipe) {
        this.recipe = recipe;
    }

    public int getStepNumber() {
        return stepNumber;
    }

    public void setStepNumber(int stepNumber) {
        if (stepNumber < 1) {
            throw new IllegalArgumentException("stepNumber must be at least 1");
        }
        this.stepNumber = stepNumber;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getInstruction() {
        return instruction;
    }

    public void setInstruction(String instruction) {
        this.instruction = Objects.requireNonNull(instruction, "instruction must not be null");
    }

    public Integer getDurationSeconds() {
        return durationSeconds;
    }

    public void setDurationSeconds(Integer durationSeconds) {
        if (durationSeconds != null && durationSeconds < 0) {
            throw new IllegalArgumentException("durationSeconds must not be negative");
        }
        this.durationSeconds = durationSeconds;
    }

    public String getTip() {
        return tip;
    }

    public void setTip(String tip) {
        this.tip = tip;
    }

    @Override
    public String toString() {
        return "CookingStep{"
                + "id=" + getId()
                + ", stepNumber=" + stepNumber
                + ", title='" + title + '\''
                + '}';
    }
}
