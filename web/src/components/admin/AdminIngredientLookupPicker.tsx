"use client";

import { Link2, Search, Unlink } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { fetchAdminIngredients } from "@/features/admin/admin-ingredients-api";
import type { AdminIngredientResponse } from "@/features/admin/types";

export interface AdminIngredientLookupPickerProps {
  inputId?: string;
  ingredientId: string | null;
  ingredientName: string;
  onSelectCatalogIngredient: (item: AdminIngredientResponse) => void;
  onUnlinkCatalogIngredient: () => void;
  onManualNameChange: (name: string) => void;
  invalid?: boolean;
  errorId?: string;
}

export function AdminIngredientLookupPicker({
  inputId: explicitInputId,
  ingredientId,
  ingredientName,
  onSelectCatalogIngredient,
  onUnlinkCatalogIngredient,
  onManualNameChange,
  invalid = false,
  errorId,
}: AdminIngredientLookupPickerProps) {
  const [searchOpen, setSearchOpen] = useState(false);
  const [searchQuery, setSearchQuery] = useState("");
  const [results, setResults] = useState<AdminIngredientResponse[]>([]);
  const [isLoading, setIsLoading] = useState(false);
  const [fetchError, setFetchError] = useState<string | null>(null);
  const [activeIndex, setActiveIndex] = useState(-1);
  const containerRef = useRef<HTMLDivElement | null>(null);
  const generatedInputId = useId();
  const inputId = explicitInputId ?? generatedInputId;
  const listboxId = useId();

  useEffect(() => {
    if (!searchOpen) {
      return;
    }

    const controller = new AbortController();
    const timer = setTimeout(async () => {
      setIsLoading(true);
      setFetchError(null);
      try {
        const trimmed = searchQuery.trim();
        const res = await fetchAdminIngredients(
          {
            q: trimmed.length >= 2 ? trimmed : undefined,
            active: true,
            page: 0,
            size: 12,
            sort: "name,asc",
          },
          controller.signal,
        );
        if (!controller.signal.aborted) {
          setResults(res.items);
          setActiveIndex(res.items.length > 0 ? 0 : -1);
        }
      } catch (err) {
        if (!controller.signal.aborted) {
          const message =
            err instanceof Error
              ? err.message
              : "Không thể tra cứu từ điển nguyên liệu.";
          setFetchError(message);
        }
      } finally {
        if (!controller.signal.aborted) {
          setIsLoading(false);
        }
      }
    }, 240);

    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [searchOpen, searchQuery]);

  useEffect(() => {
    if (!searchOpen) {
      return;
    }
    function handleOutsideClick(event: MouseEvent) {
      if (
        containerRef.current &&
        !containerRef.current.contains(event.target as Node)
      ) {
        setSearchOpen(false);
      }
    }
    document.addEventListener("mousedown", handleOutsideClick);
    return () => {
      document.removeEventListener("mousedown", handleOutsideClick);
    };
  }, [searchOpen]);

  if (ingredientId) {
    return (
      <div className="space-y-1.5">
        <div className="flex min-h-11 flex-wrap items-center justify-between gap-2 rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint/45 px-3 py-2">
          <div className="min-w-0 flex items-center gap-2">
            <Link2
              className="h-4 w-4 shrink-0 text-sage-ink"
              aria-hidden="true"
            />
            <span className="truncate text-sm font-semibold text-text-primary">
              {ingredientName}
            </span>
            <Badge variant="sage">Từ điển chuẩn</Badge>
          </div>
          <Button
            type="button"
            variant="ghost"
            size="sm"
            className="min-h-11 shrink-0"
            leftIcon={<Unlink className="h-3.5 w-3.5" />}
            onClick={() => {
              onUnlinkCatalogIngredient();
              setSearchQuery(ingredientName);
              setSearchOpen(false);
            }}
          >
            Bỏ liên kết
          </Button>
        </div>
        <p className="text-[11px] text-text-muted">
          Đang gắn với nguyên liệu danh mục chuẩn. Nhấn &quot;Bỏ liên kết&quot; nếu
          muốn chọn mục khác hoặc nhập tự do.
        </p>
      </div>
    );
  }

  return (
    <div ref={containerRef} className="relative space-y-1.5">
      <div className="flex flex-wrap gap-2">
        <div className="min-w-0 flex-1">
          <Input
            id={inputId}
            value={ingredientName}
            invalid={invalid}
            aria-describedby={errorId}
            aria-expanded={searchOpen}
            aria-controls={searchOpen ? listboxId : undefined}
            aria-autocomplete="list"
            role="combobox"
            placeholder="Nhập tên nguyên liệu hoặc chọn từ từ điển..."
            leftIcon={<Search className="h-4 w-4" />}
            onChange={(event) => {
              const val = event.target.value;
              onManualNameChange(val);
              setSearchQuery(val);
              setSearchOpen(true);
            }}
            onFocus={() => {
              setSearchQuery(ingredientName);
              setSearchOpen(true);
            }}
            onKeyDown={(event) => {
              if (!searchOpen && (event.key === "ArrowDown" || event.key === "ArrowUp")) {
                setSearchOpen(true);
                return;
              }
              if (!searchOpen) {
                return;
              }
              if (event.key === "Escape") {
                event.preventDefault();
                setSearchOpen(false);
              } else if (event.key === "ArrowDown") {
                event.preventDefault();
                if (results.length > 0) {
                  setActiveIndex((prev) => (prev + 1) % results.length);
                }
              } else if (event.key === "ArrowUp") {
                event.preventDefault();
                if (results.length > 0) {
                  setActiveIndex((prev) =>
                    prev <= 0 ? results.length - 1 : prev - 1,
                  );
                }
              } else if (event.key === "Enter" && activeIndex >= 0 && results[activeIndex]) {
                event.preventDefault();
                onSelectCatalogIngredient(results[activeIndex]);
                setSearchOpen(false);
              }
            }}
          />
        </div>
        <Button
          type="button"
          variant="outline"
          size="sm"
          className="min-h-11 shrink-0"
          onClick={() => {
            setSearchQuery(ingredientName);
            setSearchOpen((prev) => !prev);
          }}
        >
          Tra từ điển
        </Button>
      </div>

      {searchOpen && (
        <div
          id={listboxId}
          role="listbox"
          aria-label="Danh sách nguyên liệu chuẩn"
          className="absolute left-0 right-0 top-full z-30 mt-1 max-h-64 overflow-y-auto rounded-[var(--radius-control)] border border-border bg-surface p-1.5 shadow-elevated"
        >
          {isLoading ? (
            <p className="px-3 py-3 text-xs text-text-muted">
              Đang tìm trong danh mục nguyên liệu...
            </p>
          ) : fetchError ? (
            <p className="px-3 py-2.5 text-xs text-danger-ink">
              {fetchError}
            </p>
          ) : results.length === 0 ? (
            <p className="px-3 py-2.5 text-xs text-text-muted">
              {searchQuery.trim().length === 1
                ? "Nhập tối thiểu 2 ký tự để lọc chính xác từ điển, hoặc giữ nguyên tên tự do."
                : "Không tìm thấy nguyên liệu chuẩn phù hợp. Bạn vẫn có thể giữ nguyên tên nhập tự do."}
            </p>
          ) : (
            <ul className="space-y-1">
              {results.map((item, idx) => {
                const isActive = idx === activeIndex;
                return (
                  <li key={item.id}>
                    <button
                      type="button"
                      role="option"
                      aria-selected={isActive}
                      className={`flex min-h-11 w-full items-center justify-between gap-3 rounded-[var(--radius-control)] px-3 py-2 text-left text-sm transition-colors ${
                        isActive
                          ? "bg-sage-tint/70 text-text-primary"
                          : "hover:bg-surface-tint text-text-primary"
                      }`}
                      onMouseEnter={() => setActiveIndex(idx)}
                      onClick={() => {
                        onSelectCatalogIngredient(item);
                        setSearchOpen(false);
                      }}
                    >
                      <span className="min-w-0 truncate font-medium">
                        {item.name}
                      </span>
                      <span className="shrink-0 font-mono text-xs text-text-muted">
                        {item.defaultUnit}
                      </span>
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </div>
      )}
    </div>
  );
}
