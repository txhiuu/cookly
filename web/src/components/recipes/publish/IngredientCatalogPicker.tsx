"use client";

import { Check, Loader2, Search, X } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Input } from "@/components/ui/input";
import {
  MIN_INGREDIENT_QUERY_LENGTH,
  searchPublicIngredients,
  type IngredientSummaryResponse,
} from "@/features/recipes/ingredients-api";

export interface IngredientCatalogPickerProps {
  inputId: string;
  value: string;
  selectedIngredientId: string | null;
  selectedCode: string | null;
  disabled?: boolean;
  invalid?: boolean;
  errorId?: string;
  onNameChange: (name: string) => void;
  onSelectCatalog: (ingredient: IngredientSummaryResponse) => void;
  onClearCatalog: () => void;
}

export function IngredientCatalogPicker({
  inputId,
  value,
  selectedIngredientId,
  selectedCode,
  disabled = false,
  invalid = false,
  errorId,
  onNameChange,
  onSelectCatalog,
  onClearCatalog,
}: IngredientCatalogPickerProps) {
  const [open, setOpen] = useState(false);
  const [loading, setLoading] = useState(false);
  const [loadFailed, setLoadFailed] = useState(false);
  const [results, setResults] = useState<IngredientSummaryResponse[]>([]);
  const containerRef = useRef<HTMLDivElement | null>(null);
  const listboxId = useId();

  useEffect(() => {
    const handleOutside = (event: MouseEvent) => {
      if (
        containerRef.current &&
        !containerRef.current.contains(event.target as Node)
      ) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", handleOutside);
    return () => document.removeEventListener("mousedown", handleOutside);
  }, []);

  useEffect(() => {
    if (!open || disabled) {
      return;
    }

    const trimmed = value.trim();
    if (trimmed.length === 1) {
      return;
    }

    const controller = new AbortController();
    const timer = setTimeout(async () => {
      setLoading(true);
      setLoadFailed(false);
      try {
        const res = await searchPublicIngredients({
          q: trimmed.length >= MIN_INGREDIENT_QUERY_LENGTH ? trimmed : undefined,
          size: 8,
          signal: controller.signal,
        });
        if (!controller.signal.aborted) {
          setResults(res.items);
        }
      } catch (err) {
        if (!controller.signal.aborted && (err as { isAborted?: boolean })?.isAborted !== true) {
          setResults([]);
          setLoadFailed(true);
        }
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      }
    }, 220);

    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [open, value, disabled]);

  const trimmedLen = value.trim().length;

  return (
    <div ref={containerRef} className="relative">
      <Input
        id={inputId}
        type="text"
        value={value}
        disabled={disabled}
        invalid={invalid}
        role="combobox"
        aria-expanded={open}
        aria-controls={open ? listboxId : undefined}
        aria-autocomplete="list"
        aria-describedby={errorId}
        placeholder="Tìm từ danh mục (từ 2 ký tự) hoặc nhập tên nguyên liệu"
        leftIcon={<Search className="h-4 w-4" />}
        rightElement={
          selectedIngredientId ? (
            <button
              type="button"
              disabled={disabled}
              onClick={onClearCatalog}
              aria-label="Bỏ liên kết nguyên liệu chuẩn"
              className="inline-flex h-7 w-7 items-center justify-center rounded-full text-text-secondary hover:bg-surface-tint hover:text-text-primary focus-visible:outline-2 focus-visible:outline-terracotta"
            >
              <X className="h-3.5 w-3.5" aria-hidden="true" />
            </button>
          ) : null
        }
        onFocus={() => setOpen(true)}
        onChange={(event) => {
          onNameChange(event.target.value);
          if (!open) setOpen(true);
        }}
        onKeyDown={(event) => {
          if (event.key === "Escape") {
            setOpen(false);
          }
        }}
      />

      {selectedIngredientId && (
        <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
          <Badge variant="sage">
            <Check className="h-3 w-3" aria-hidden="true" />
            Nguyên liệu chuẩn{selectedCode ? ` • ${selectedCode}` : ""}
          </Badge>
        </div>
      )}

      {open && !disabled && (
        <div
          id={listboxId}
          role="listbox"
          aria-label="Gợi ý nguyên liệu chuẩn"
          className="absolute z-30 mt-1.5 max-h-60 w-full overflow-y-auto rounded-[var(--radius-control)] border border-border bg-surface p-1.5 shadow-elevated"
        >
          {trimmedLen === 1 ? (
            <p className="px-2.5 py-2 text-xs text-text-muted">
              Nhập thêm ít nhất 1 ký tự để tìm trong danh mục nguyên liệu chuẩn,
              hoặc giữ nguyên tên tự do.
            </p>
          ) : loading ? (
            <div className="flex items-center gap-2 px-2.5 py-2 text-xs text-text-muted">
              <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" />
              Đang tìm nguyên liệu từ máy chủ...
            </div>
          ) : loadFailed ? (
            <p className="px-2.5 py-2 text-xs text-text-muted">
              Không tải được danh mục gợi ý lúc này. Bạn vẫn có thể giữ tên
              nguyên liệu tự do.
            </p>
          ) : results.length === 0 ? (
            <p className="px-2.5 py-2 text-xs text-text-muted">
              Chưa có mục trùng khớp trong từ điển chuẩn. Công thức sẽ dùng tên
              nguyên liệu bạn đã nhập.
            </p>
          ) : (
            results.map((item) => {
              const isSelected = item.id === selectedIngredientId;
              return (
                <button
                  key={item.id}
                  type="button"
                  role="option"
                  aria-selected={isSelected}
                  onClick={() => {
                    onSelectCatalog(item);
                    setOpen(false);
                  }}
                  className="flex w-full items-center justify-between gap-2 rounded-[var(--radius-control)] px-2.5 py-2 text-left text-sm transition-colors hover:bg-surface-tint focus-visible:bg-surface-tint focus-visible:outline-none"
                >
                  <div className="min-w-0">
                    <p className="truncate font-medium text-text-primary">
                      {item.name}
                    </p>
                    <p className="truncate text-xs text-text-muted">
                      {item.defaultUnit
                        ? `Đơn vị mặc định: ${item.defaultUnit}`
                        : "Tùy chọn đơn vị"}
                      {item.allowedUnits.length > 0
                        ? ` • Cho phép: ${item.allowedUnits.join(", ")}`
                        : ""}
                    </p>
                  </div>
                  {item.ingredientGroup && (
                    <Badge variant="outline" className="shrink-0">
                      {item.ingredientGroup}
                    </Badge>
                  )}
                </button>
              );
            })
          )}
        </div>
      )}
    </div>
  );
}
