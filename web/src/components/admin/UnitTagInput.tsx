"use client";

import { Lock, Plus, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/cn";
import {
  collapseIngredientWhitespace,
  INGREDIENT_LIMITS,
  normalizeAndOrderAllowedUnits,
  tryAddAllowedUnit,
} from "@/features/admin/admin-ingredient-schemas";

export interface UnitTagInputProps {
  defaultUnit: string;
  allowedUnits: readonly string[];
  onChange: (nextUnits: string[]) => void;
  errorMessage?: string;
  disabled?: boolean;
  inputId?: string;
}

export function UnitTagInput({
  defaultUnit,
  allowedUnits,
  onChange,
  errorMessage,
  disabled = false,
  inputId,
}: UnitTagInputProps) {
  const generatedId = useId();
  const fieldId = inputId ?? `${generatedId}-unit-input`;
  const hintId = `${fieldId}-hint`;
  const counterId = `${fieldId}-counter`;
  const errorId = `${fieldId}-error`;

  const [draftUnit, setDraftUnit] = useState("");
  const [localError, setLocalError] = useState<string | null>(null);
  const unitInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    const el = unitInputRef.current;
    if (!el) return;
    // Block Chromium native implicit form submission at target phase before bubbling
    // while still allowing React's delegated onKeyDown to execute handleAddUnit().
    const preventEnterFormSubmit = (nativeEvent: globalThis.KeyboardEvent) => {
      if (nativeEvent.key === "Enter") {
        nativeEvent.preventDefault();
      }
    };
    el.addEventListener("keydown", preventEnterFormSubmit);
    el.addEventListener("keypress", preventEnterFormSubmit);
    return () => {
      el.removeEventListener("keydown", preventEnterFormSubmit);
      el.removeEventListener("keypress", preventEnterFormSubmit);
    };
  }, []);

  const orderedUnits = normalizeAndOrderAllowedUnits(defaultUnit, allowedUnits);
  const normalizedDefaultLower = collapseIngredientWhitespace(defaultUnit).toLowerCase();
  const combinedError = localError ?? errorMessage ?? null;
  const atLimit = orderedUnits.length >= INGREDIENT_LIMITS.allowedUnitsMax;

  const describedBy = [hintId, counterId, combinedError ? errorId : null]
    .filter(Boolean)
    .join(" ");

  const handleAddUnit = () => {
    if (disabled) {
      return;
    }
    const result = tryAddAllowedUnit(draftUnit, orderedUnits, defaultUnit);
    if (!result.ok) {
      setLocalError(result.errorMessage);
      return;
    }
    setLocalError(null);
    setDraftUnit("");
    onChange(result.units);
  };

  const handleRemoveUnit = (unitToRemove: string) => {
    if (disabled) {
      return;
    }
    const removeLower = unitToRemove.trim().toLowerCase();
    if (normalizedDefaultLower && removeLower === normalizedDefaultLower) {
      return;
    }
    const nextUnits = orderedUnits.filter(
      (item) => item.trim().toLowerCase() !== removeLower,
    );
    setLocalError(null);
    onChange(nextUnits);
  };

  const handleKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === "Enter") {
      event.preventDefault();
      event.stopPropagation();
      handleAddUnit();
    }
  };

  return (
    <div className="space-y-2.5 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <label
          htmlFor={fieldId}
          className="text-sm font-semibold text-text-primary"
        >
          Các đơn vị cho phép (<code className="font-mono text-xs">allowedUnits</code>)
        </label>
        <span
          id={counterId}
          className="rounded-full border border-border bg-surface px-2.5 py-0.5 text-xs font-semibold text-text-muted tabular-nums"
        >
          {orderedUnits.length} / {INGREDIENT_LIMITS.allowedUnitsMax} đơn vị
        </span>
      </div>

      <p id={hintId} className="text-xs leading-relaxed text-text-muted">
        Đơn vị mặc định luôn được ghim ở vị trí đầu tiên và tự động đồng bộ khi lưu.
        Nhập đơn vị khác rồi nhấn <kbd className="rounded border border-border bg-surface px-1 py-0.5 font-mono text-[11px]">Enter</kbd> hoặc bấm{" "}
        <strong>Thêm đơn vị</strong>.
      </p>

      <div className="flex flex-col gap-2 sm:flex-row sm:items-stretch">
        <div className="min-w-0 flex-1">
          <Input
            ref={unitInputRef}
            id={fieldId}
            data-prevent-enter-submit="true"
            value={draftUnit}
            disabled={disabled}
            invalid={Boolean(combinedError)}
            placeholder="VD: kg, lạng, thìa canh..."
            aria-describedby={describedBy}
            onChange={(event) => {
              setDraftUnit(event.target.value);
              if (localError) {
                setLocalError(null);
              }
            }}
            onKeyDown={handleKeyDown}
          />
        </div>
        <Button
          type="button"
          variant="outline"
          size="md"
          className="min-h-11 shrink-0"
          disabled={disabled || atLimit}
          leftIcon={<Plus className="h-4 w-4" />}
          onClick={handleAddUnit}
        >
          Thêm đơn vị
        </Button>
      </div>

      {combinedError && (
        <p
          id={errorId}
          role="alert"
          className="text-xs font-medium text-danger-ink"
        >
          {combinedError}
        </p>
      )}

      {orderedUnits.length > 0 ? (
        <ul
          aria-label="Danh sách đơn vị cho phép"
          className="flex flex-wrap gap-2 pt-1"
        >
          {orderedUnits.map((unit) => {
            const isDefault =
              Boolean(normalizedDefaultLower) &&
              unit.toLowerCase() === normalizedDefaultLower;
            return (
              <li key={unit.toLowerCase()}>
                <span
                  className={cn(
                    "inline-flex min-h-9 items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-semibold",
                    isDefault
                      ? "border-sage/45 bg-sage-tint text-sage-ink"
                      : "border-border bg-surface text-text-primary",
                  )}
                >
                  <span>{unit}</span>
                  {isDefault ? (
                    <span
                      title="Đơn vị mặc định luôn đứng đầu danh sách và không thể gỡ trực tiếp."
                      className="inline-flex items-center gap-1 rounded-full bg-surface px-2 py-0.5 text-[10px] font-bold tracking-wide uppercase text-sage-ink"
                    >
                      <Lock className="h-2.5 w-2.5" aria-hidden="true" />
                      Mặc định
                    </span>
                  ) : (
                    <button
                      type="button"
                      disabled={disabled}
                      aria-label={`Xóa đơn vị ${unit}`}
                      onClick={() => handleRemoveUnit(unit)}
                      className="inline-flex h-6 w-6 items-center justify-center rounded-full text-text-muted transition-colors hover:bg-danger-tint hover:text-danger-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta disabled:cursor-not-allowed disabled:opacity-50"
                    >
                      <X className="h-3.5 w-3.5" aria-hidden="true" />
                    </button>
                  )}
                </span>
              </li>
            );
          })}
        </ul>
      ) : (
        <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface px-3 py-2 text-xs text-text-muted">
          Chưa có đơn vị nào. Khi bạn nhập Đơn vị mặc định ở trên, hệ thống sẽ tự động ghim vào vị trí đầu tiên.
        </p>
      )}
    </div>
  );
}
