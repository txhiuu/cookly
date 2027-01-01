"use client";

import { Plus, Tags, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import {
  INGREDIENT_LIMITS,
  normalizeIngredientAliases,
  tryAddIngredientAlias,
} from "@/features/admin/admin-ingredient-schemas";

export interface AliasTagInputProps {
  canonicalName: string;
  aliases: readonly string[];
  onChange: (nextAliases: string[]) => void;
  onClearExternalError?: () => void;
  errorMessage?: string;
  disabled?: boolean;
  inputId?: string;
}

export function AliasTagInput({
  canonicalName,
  aliases,
  onChange,
  onClearExternalError,
  errorMessage,
  disabled = false,
  inputId,
}: AliasTagInputProps) {
  const generatedId = useId();
  const fieldId = inputId ?? `${generatedId}-alias-input`;
  const hintId = `${fieldId}-hint`;
  const counterId = `${fieldId}-counter`;
  const errorId = `${fieldId}-error`;

  const [draftAlias, setDraftAlias] = useState("");
  const [localError, setLocalError] = useState<string | null>(null);
  const aliasInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    const el = aliasInputRef.current;
    if (!el) return;
    // Block Chromium native implicit form submission at target phase before bubbling
    // while still allowing React's delegated onKeyDown to execute handleAddAlias().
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

  const normalizedAliases = normalizeIngredientAliases(aliases, canonicalName);
  const combinedError = localError ?? errorMessage ?? null;
  const atLimit = normalizedAliases.length >= INGREDIENT_LIMITS.aliasesMax;

  const describedBy = [hintId, counterId, combinedError ? errorId : null]
    .filter(Boolean)
    .join(" ");

  const handleAddAlias = () => {
    if (disabled) {
      return;
    }
    const result = tryAddIngredientAlias(
      draftAlias,
      normalizedAliases,
      canonicalName,
    );
    if (!result.ok) {
      setLocalError(result.errorMessage);
      return;
    }
    setLocalError(null);
    onClearExternalError?.();
    setDraftAlias("");
    onChange(result.aliases);
  };

  const handleRemoveAlias = (aliasToRemove: string) => {
    if (disabled) {
      return;
    }
    const nextAliases = normalizedAliases.filter(
      (item) => item !== aliasToRemove,
    );
    setLocalError(null);
    onClearExternalError?.();
    onChange(nextAliases);
  };

  const handleKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === "Enter") {
      event.preventDefault();
      event.stopPropagation();
      handleAddAlias();
    }
  };

  return (
    <div className="space-y-2.5 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <label
          htmlFor={fieldId}
          className="inline-flex items-center gap-1.5 text-sm font-semibold text-text-primary"
        >
          <Tags className="h-4 w-4 text-sage-ink" aria-hidden="true" />
          <span>
            Tên gọi khác / vùng miền (<code className="font-mono text-xs">aliases</code>)
          </span>
        </label>
        <span
          id={counterId}
          className="rounded-full border border-border bg-surface px-2.5 py-0.5 text-xs font-semibold text-text-muted tabular-nums"
        >
          {normalizedAliases.length} / {INGREDIENT_LIMITS.aliasesMax} tên gọi khác
        </span>
      </div>

      <p id={hintId} className="text-xs leading-relaxed text-text-muted">
        Dùng cho tìm kiếm thông minh theo nguyên liệu (ví dụ:{" "}
        <span className="font-medium text-text-primary">Thơm</span>,{" "}
        <span className="font-medium text-text-primary">Khóm</span> trỏ về{" "}
        <span className="font-medium text-text-primary">Dứa</span>). Nhập tên
        đồng nghĩa rồi nhấn{" "}
        <kbd className="rounded border border-border bg-surface px-1 py-0.5 font-mono text-[11px]">
          Enter
        </kbd>{" "}
        hoặc bấm <strong>Thêm đồng nghĩa</strong>.
      </p>

      <div className="flex flex-col gap-2 sm:flex-row sm:items-stretch">
        <div className="min-w-0 flex-1">
          <Input
            ref={aliasInputRef}
            id={fieldId}
            data-prevent-enter-submit="true"
            value={draftAlias}
            disabled={disabled}
            invalid={Boolean(combinedError)}
            placeholder="VD: Thơm, Khóm, Trái thơm..."
            aria-describedby={describedBy}
            onChange={(event) => {
              setDraftAlias(event.target.value);
              if (localError) {
                setLocalError(null);
              }
              if (errorMessage) {
                onClearExternalError?.();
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
          onClick={handleAddAlias}
        >
          Thêm đồng nghĩa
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

      {normalizedAliases.length > 0 ? (
        <ul
          aria-label="Danh sách tên gọi khác của nguyên liệu"
          className="flex flex-wrap gap-2 pt-1"
        >
          {normalizedAliases.map((alias) => (
            <li key={alias}>
              <span className="inline-flex min-h-9 items-center gap-1.5 rounded-full border border-border bg-surface px-3 py-1 text-xs font-semibold text-text-primary">
                <span>{alias}</span>
                <button
                  type="button"
                  disabled={disabled}
                  aria-label={`Xóa tên đồng nghĩa ${alias}`}
                  onClick={() => handleRemoveAlias(alias)}
                  className="inline-flex h-6 w-6 items-center justify-center rounded-full text-text-muted transition-colors hover:bg-danger-tint hover:text-danger-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta disabled:cursor-not-allowed disabled:opacity-50"
                >
                  <X className="h-3.5 w-3.5" aria-hidden="true" />
                </button>
              </span>
            </li>
          ))}
        </ul>
      ) : (
        <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface px-3 py-2 text-xs text-text-muted">
          Chưa có tên đồng nghĩa. Nếu nguyên liệu có tên gọi vùng miền khác, hãy thêm tại đây để chuẩn hóa tìm kiếm.
        </p>
      )}
    </div>
  );
}
