"use client";

import {
  ChevronLeft,
  ChevronRight,
  Plus,
  Refrigerator,
  RotateCcw,
  Search,
  Trash2,
  X,
} from "lucide-react";
import {
  useCallback,
  useEffect,
  useId,
  useRef,
  useState,
  type KeyboardEvent,
} from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Input } from "@/components/ui/input";
import { RecipeCardSkeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import {
  MAX_INGREDIENT_QUERY_LENGTH,
  MIN_INGREDIENT_QUERY_LENGTH,
  searchPublicIngredients,
  type IngredientSummaryResponse,
} from "@/features/recipes/ingredients-api";
import {
  DEFAULT_SMART_SEARCH_PAGE_SIZE,
  executeSmartIngredientSearch,
  MAX_SMART_SEARCH_INGREDIENTS,
} from "@/features/recipes/public-recipes-api";
import {
  containsHtmlMarkup,
  normalizeVietnameseSearchKey,
} from "@/features/recipes/recipe-publish-schemas";
import type {
  SmartIngredientSearchRequestPayload,
  SmartIngredientSearchResult,
} from "@/features/recipes/types";
import { cn } from "@/lib/cn";
import { getUserFriendlyErrorMessage, normalizeApiError } from "@/lib/errors";
import type { PageMeta } from "@/types/api";
import { SmartSearchRecipeCard } from "./SmartSearchRecipeCard";

export interface SelectedFridgeIngredient {
  chipKey: string;
  id?: string;
  label: string;
  matchedAlias?: string | null;
  aliases: string[];
  normalizedTerms: string[];
}

interface ExecutedSearchState {
  items: SmartIngredientSearchResult[];
  meta: PageMeta | null;
  payload: SmartIngredientSearchRequestPayload;
  searchedLabels: string[];
}

const AUTOCOMPLETE_DEBOUNCE_MS = 100;
const AUTOCOMPLETE_PAGE_SIZE = 12;

function buildCatalogNormalizedTerms(
  item: IngredientSummaryResponse,
): string[] {
  const keys = new Set<string>();
  const nameKey = normalizeVietnameseSearchKey(item.name);
  if (nameKey) {
    keys.add(nameKey);
  }
  for (const alias of item.aliases ?? []) {
    const aliasKey = normalizeVietnameseSearchKey(alias);
    if (aliasKey) {
      keys.add(aliasKey);
    }
  }
  return Array.from(keys);
}

function findMatchingAliasLabel(
  item: IngredientSummaryResponse,
  rawQuery: string,
): string | null {
  const queryKey = normalizeVietnameseSearchKey(rawQuery);
  if (!queryKey) {
    return null;
  }
  const canonicalKey = normalizeVietnameseSearchKey(item.name);
  if (canonicalKey.includes(queryKey)) {
    return null;
  }
  for (const alias of item.aliases ?? []) {
    if (normalizeVietnameseSearchKey(alias).includes(queryKey)) {
      return alias;
    }
  }
  return null;
}

function findDuplicateChip(
  chips: readonly SelectedFridgeIngredient[],
  candidateTerms: readonly string[],
  candidateId?: string,
): SelectedFridgeIngredient | undefined {
  return chips.find((chip) => {
    if (candidateId && chip.id && chip.id === candidateId) {
      return true;
    }
    return chip.normalizedTerms.some((term) => candidateTerms.includes(term));
  });
}

function buildSmartSearchPayload(
  chips: readonly SelectedFridgeIngredient[],
): SmartIngredientSearchRequestPayload {
  const ingredientIds: string[] = [];
  const ingredientNames: string[] = [];
  for (const chip of chips) {
    if (chip.id) {
      ingredientIds.push(chip.id);
    } else {
      ingredientNames.push(chip.label);
    }
  }
  return {
    ...(ingredientIds.length > 0 ? { ingredientIds } : {}),
    ...(ingredientNames.length > 0 ? { ingredientNames } : {}),
  };
}

function getVisiblePageNumbers(
  currentPage: number,
  totalPages: number,
): number[] {
  const maxVisible = 5;
  if (totalPages <= maxVisible) {
    return Array.from({ length: totalPages }, (_, index) => index);
  }
  let start = Math.max(0, currentPage - 2);
  const end = Math.min(totalPages - 1, start + maxVisible - 1);
  if (end - start + 1 < maxVisible) {
    start = Math.max(0, end - maxVisible + 1);
  }
  const pages: number[] = [];
  for (let page = start; page <= end; page += 1) {
    pages.push(page);
  }
  return pages;
}

export function SmartIngredientSearchPanel() {
  const baseId = useId();
  const inputId = `${baseId}-smart-input`;
  const listboxId = `${baseId}-smart-listbox`;
  const inputErrorId = `${baseId}-smart-input-error`;
  const helperId = `${baseId}-smart-helper`;

  const containerRef = useRef<HTMLDivElement | null>(null);
  const inputRef = useRef<HTMLInputElement | null>(null);
  const autocompleteAbortRef = useRef<AbortController | null>(null);
  const autocompleteSeqRef = useRef(0);
  const searchAbortRef = useRef<AbortController | null>(null);
  const isSearchingRef = useRef(false);

  const [selectedChips, setSelectedChips] = useState<
    SelectedFridgeIngredient[]
  >([]);
  const [draftInput, setDraftInput] = useState("");
  const [inputError, setInputError] = useState<string | null>(null);

  const [dropdownOpen, setDropdownOpen] = useState(false);
  const [suggestions, setSuggestions] = useState<IngredientSummaryResponse[]>(
    [],
  );
  const [suggestionsLoading, setSuggestionsLoading] = useState(false);
  const [suggestionsError, setSuggestionsError] = useState<string | null>(null);

  const [isSearching, setIsSearching] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [executedSearch, setExecutedSearch] =
    useState<ExecutedSearchState | null>(null);

  const trimmedDraft = draftInput.trim().replace(/\s+/g, " ");
  const hasOneCharOnly =
    trimmedDraft.length > 0 &&
    trimmedDraft.length < MIN_INGREDIENT_QUERY_LENGTH;

  useEffect(() => {
    const handleOutsidePointerDown = (event: PointerEvent) => {
      if (
        containerRef.current &&
        !containerRef.current.contains(event.target as Node)
      ) {
        setDropdownOpen(false);
      }
    };
    document.addEventListener("pointerdown", handleOutsidePointerDown);
    return () => {
      document.removeEventListener("pointerdown", handleOutsidePointerDown);
      autocompleteAbortRef.current?.abort();
      searchAbortRef.current?.abort();
    };
  }, []);

  useEffect(() => {
    autocompleteAbortRef.current?.abort();
    const requestSeq = ++autocompleteSeqRef.current;

    if (!dropdownOpen && trimmedDraft.length === 0) {
      return;
    }

    if (
      trimmedDraft.length > MAX_INGREDIENT_QUERY_LENGTH ||
      containsHtmlMarkup(trimmedDraft) ||
      hasOneCharOnly
    ) {
      return;
    }

    const delay = trimmedDraft.length === 0 ? 0 : AUTOCOMPLETE_DEBOUNCE_MS;
    const timer = window.setTimeout(() => {
      const controller = new AbortController();
      autocompleteAbortRef.current = controller;
      setSuggestionsLoading(true);
      setSuggestionsError(null);

      void searchPublicIngredients({
        q: trimmedDraft.length >= MIN_INGREDIENT_QUERY_LENGTH ? trimmedDraft : undefined,
        size: AUTOCOMPLETE_PAGE_SIZE,
        signal: controller.signal,
      })
        .then((result) => {
          if (
            requestSeq !== autocompleteSeqRef.current ||
            controller.signal.aborted
          ) {
            return;
          }
          setSuggestions(result.items);
          setSuggestionsLoading(false);
        })
        .catch((err: unknown) => {
          const normalized = normalizeApiError(err);
          if (
            normalized.isAborted ||
            requestSeq !== autocompleteSeqRef.current ||
            controller.signal.aborted
          ) {
            return;
          }
          setSuggestions([]);
          setSuggestionsLoading(false);
          setSuggestionsError(
            "Không tải được gợi ý từ danh mục lúc này. Bạn vẫn có thể bấm \"Thêm nguyên liệu\" để tìm theo tên tự nhập.",
          );
        });
    }, delay);

    return () => {
      window.clearTimeout(timer);
    };
  }, [dropdownOpen, hasOneCharOnly, trimmedDraft]);

  const validateRawIngredientInput = (
    rawText: string,
  ): { valid: true; normalizedText: string; searchKey: string } | { valid: false; message: string } => {
    const cleaned = rawText.trim().replace(/\s+/g, " ");
    if (!cleaned) {
      return {
        valid: false,
        message: "Vui lòng nhập tên nguyên liệu trước khi thêm.",
      };
    }
    if (cleaned.length < MIN_INGREDIENT_QUERY_LENGTH) {
      return {
        valid: false,
        message: `Tên nguyên liệu cần tối thiểu ${MIN_INGREDIENT_QUERY_LENGTH} ký tự.`,
      };
    }
    if (cleaned.length > MAX_INGREDIENT_QUERY_LENGTH) {
      return {
        valid: false,
        message: `Tên nguyên liệu tối đa ${MAX_INGREDIENT_QUERY_LENGTH} ký tự.`,
      };
    }
    if (containsHtmlMarkup(cleaned)) {
      return {
        valid: false,
        message: "Tên nguyên liệu không được chứa mã HTML hoặc ký tự điều khiển.",
      };
    }
    const searchKey = normalizeVietnameseSearchKey(cleaned);
    if (!searchKey) {
      return {
        valid: false,
        message: "Tên nguyên liệu phải chứa chữ cái hoặc chữ số hợp lệ.",
      };
    }
    return { valid: true, normalizedText: cleaned, searchKey };
  };

  const addCatalogIngredient = (item: IngredientSummaryResponse) => {
    if (selectedChips.length >= MAX_SMART_SEARCH_INGREDIENTS) {
      setInputError(
        `Bạn chỉ có thể chọn tối đa ${MAX_SMART_SEARCH_INGREDIENTS} nguyên liệu cho mỗi lần tìm kiếm.`,
      );
      return;
    }

    const terms = buildCatalogNormalizedTerms(item);
    const duplicate = findDuplicateChip(selectedChips, terms, item.id);
    if (duplicate) {
      setInputError(
        `Nguyên liệu "${duplicate.label}" đã có trong danh sách của bạn.`,
      );
      return;
    }

    const matchedAlias = findMatchingAliasLabel(item, trimmedDraft);
    const nextChip: SelectedFridgeIngredient = {
      chipKey: `id:${item.id}`,
      id: item.id,
      label: item.name,
      matchedAlias,
      aliases: item.aliases ?? [],
      normalizedTerms: terms,
    };

    setSelectedChips((prev) => [...prev, nextChip]);
    setDraftInput("");
    setInputError(null);
    setSearchError(null);
    setDropdownOpen(false);
    inputRef.current?.focus();
  };

  const addFreeTextIngredient = () => {
    if (selectedChips.length >= MAX_SMART_SEARCH_INGREDIENTS) {
      setInputError(
        `Bạn chỉ có thể chọn tối đa ${MAX_SMART_SEARCH_INGREDIENTS} nguyên liệu cho mỗi lần tìm kiếm.`,
      );
      return;
    }

    const validation = validateRawIngredientInput(draftInput);
    if (!validation.valid) {
      setInputError(validation.message);
      return;
    }

    const duplicate = findDuplicateChip(selectedChips, [validation.searchKey]);
    if (duplicate) {
      setInputError(
        duplicate.label.toLowerCase() !== validation.normalizedText.toLowerCase()
          ? `Nguyên liệu "${validation.normalizedText}" trùng với "${duplicate.label}" đã có trong danh sách.`
          : `Nguyên liệu "${duplicate.label}" đã có trong danh sách.`,
      );
      return;
    }

    const nextChip: SelectedFridgeIngredient = {
      chipKey: `name:${validation.searchKey}`,
      label: validation.normalizedText,
      matchedAlias: null,
      aliases: [],
      normalizedTerms: [validation.searchKey],
    };

    setSelectedChips((prev) => [...prev, nextChip]);
    setDraftInput("");
    setInputError(null);
    setSearchError(null);
    setDropdownOpen(false);
    inputRef.current?.focus();
  };

  const removeChip = (chipKey: string) => {
    setSelectedChips((prev) => prev.filter((item) => item.chipKey !== chipKey));
    setInputError(null);
  };

  const clearAllChips = () => {
    searchAbortRef.current?.abort();
    isSearchingRef.current = false;
    setSelectedChips([]);
    setDraftInput("");
    setInputError(null);
    setSearchError(null);
    setIsSearching(false);
    setExecutedSearch(null);
    inputRef.current?.focus();
  };

  const runSmartSearch = useCallback(
    async (
      payload: SmartIngredientSearchRequestPayload,
      labels: string[],
      page = 0,
    ) => {
      if (isSearchingRef.current) {
        return;
      }

      searchAbortRef.current?.abort();
      const controller = new AbortController();
      searchAbortRef.current = controller;
      isSearchingRef.current = true;
      setIsSearching(true);
      setSearchError(null);

      try {
        const result = await executeSmartIngredientSearch(payload, {
          page,
          size: DEFAULT_SMART_SEARCH_PAGE_SIZE,
          signal: controller.signal,
        });
        if (controller.signal.aborted) {
          return;
        }
        setExecutedSearch({
          items: result.items,
          meta: result.meta,
          payload,
          searchedLabels: labels,
        });
      } catch (err: unknown) {
        const normalized = normalizeApiError(err);
        if (normalized.isAborted || controller.signal.aborted) {
          return;
        }
        const rawCause =
          err instanceof Error && err.cause
            ? normalizeApiError(err.cause)
            : normalized;
        setSearchError(
          err instanceof Error && err.message
            ? err.message
            : getUserFriendlyErrorMessage(rawCause),
        );
      } finally {
        if (!controller.signal.aborted) {
          isSearchingRef.current = false;
          setIsSearching(false);
        }
      }
    },
    [],
  );

  const handleSubmitSmartSearch = () => {
    if (isSearchingRef.current) {
      return;
    }

    let targetChips = selectedChips;

    if (targetChips.length === 0) {
      if (!trimmedDraft) {
        setInputError(
          "Vui lòng thêm ít nhất 1 nguyên liệu đang có để tìm công thức phù hợp.",
        );
        return;
      }
      const validation = validateRawIngredientInput(draftInput);
      if (!validation.valid) {
        setInputError(validation.message);
        return;
      }
      const promotedChip: SelectedFridgeIngredient = {
        chipKey: `name:${validation.searchKey}`,
        label: validation.normalizedText,
        matchedAlias: null,
        aliases: [],
        normalizedTerms: [validation.searchKey],
      };
      targetChips = [promotedChip];
      setSelectedChips(targetChips);
      setDraftInput("");
    } else if (trimmedDraft.length > 0 && trimmedDraft.length < MIN_INGREDIENT_QUERY_LENGTH) {
      setInputError(
        `Tên nguyên liệu đang gõ cần tối thiểu ${MIN_INGREDIENT_QUERY_LENGTH} ký tự để thêm vào danh sách.`,
      );
      return;
    }

    setInputError(null);
    setDropdownOpen(false);
    const payload = buildSmartSearchPayload(targetChips);
    const labels = targetChips.map((chip) => chip.label);
    void runSmartSearch(payload, labels, 0);
  };

  const handleInputKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === "Escape") {
      setDropdownOpen(false);
      return;
    }
    if (event.key === "Enter") {
      event.preventDefault();
      if (trimmedDraft.length >= MIN_INGREDIENT_QUERY_LENGTH) {
        addFreeTextIngredient();
      } else if (trimmedDraft.length === 0 && selectedChips.length > 0) {
        handleSubmitSmartSearch();
      } else if (trimmedDraft.length === 1) {
        setInputError(
          `Tên nguyên liệu cần tối thiểu ${MIN_INGREDIENT_QUERY_LENGTH} ký tự.`,
        );
      }
    }
  };

  const describedBy = [
    helperId,
    inputError ? inputErrorId : null,
  ]
    .filter(Boolean)
    .join(" ");

  const currentMeta = executedSearch?.meta ?? null;
  const currentTotalPages = currentMeta ? Math.max(1, currentMeta.totalPages) : 0;
  const visiblePages =
    currentMeta && currentTotalPages > 1
      ? getVisiblePageNumbers(currentMeta.page, currentTotalPages)
      : [];

  return (
    <div className="space-y-8">
      <div
        ref={containerRef}
        className="space-y-5 rounded-[var(--radius-panel)] border border-border bg-surface p-4 shadow-xs sm:p-6"
      >
        <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
          <div className="space-y-1">
            <div className="inline-flex items-center gap-2 text-xs font-semibold tracking-wider uppercase text-sage-ink">
              <Refrigerator className="h-4 w-4" aria-hidden="true" />
              <span>Tìm kiếm thông minh theo từ điển nguyên liệu</span>
            </div>
            <Heading variant="h2" as="h2">
              Nguyên liệu trong tủ lạnh
            </Heading>
            <Text variant="body-sm" muted className="max-w-2xl">
              Chọn nguyên liệu đang có hoặc nhập tên gọi quen thuộc (như{" "}
              <span className="font-semibold text-text-primary">Thơm</span> cho{" "}
              <span className="font-semibold text-text-primary">Dứa</span>). Hệ
              thống ưu tiên món ăn khớp nhiều nguyên liệu bắt buộc nhất.
            </Text>
          </div>

          <Badge variant="neutral" tabularNums className="self-start">
            {selectedChips.length} / {MAX_SMART_SEARCH_INGREDIENTS} nguyên liệu
          </Badge>
        </div>

        <div className="space-y-3">
          <label
            htmlFor={inputId}
            className="block text-xs font-semibold text-text-primary"
          >
            Thêm nguyên liệu bạn đang có
          </label>

          <div className="relative flex flex-col gap-2.5 sm:flex-row sm:items-stretch">
            <div className="relative min-w-0 flex-1">
              <Input
                ref={inputRef}
                id={inputId}
                role="combobox"
                aria-expanded={dropdownOpen}
                aria-controls={listboxId}
                aria-autocomplete="list"
                aria-describedby={describedBy}
                value={draftInput}
                invalid={Boolean(inputError)}
                placeholder="Nhập tên nguyên liệu (VD: Thịt bò, Trứng gà, Thơm...)"
                onFocus={() => setDropdownOpen(true)}
                onChange={(event) => {
                  const nextVal = event.target.value;
                  const nextTrimmed = nextVal.trim().replace(/\s+/g, " ");
                  setDraftInput(nextVal);
                  setDropdownOpen(true);
                  if (inputError) {
                    setInputError(null);
                  }
                  if (
                    (nextTrimmed.length > 0 &&
                      nextTrimmed.length < MIN_INGREDIENT_QUERY_LENGTH) ||
                    nextTrimmed.length > MAX_INGREDIENT_QUERY_LENGTH ||
                    containsHtmlMarkup(nextTrimmed)
                  ) {
                    setSuggestions([]);
                    setSuggestionsLoading(false);
                    setSuggestionsError(null);
                  }
                }}
                onKeyDown={handleInputKeyDown}
              />

              {dropdownOpen && (
                <div
                  id={listboxId}
                  role="listbox"
                  aria-label="Gợi ý nguyên liệu chuẩn từ danh mục"
                  className="absolute top-full right-0 left-0 z-30 mt-1.5 max-h-72 overflow-y-auto rounded-[var(--radius-panel)] border border-border bg-surface p-1.5 shadow-lg"
                >
                  {hasOneCharOnly ? (
                    <p className="px-3 py-2.5 text-xs text-text-muted">
                      Nhập ít nhất 2 ký tự để gợi ý nguyên liệu từ danh mục.
                    </p>
                  ) : suggestionsLoading ? (
                    <p className="px-3 py-2.5 text-xs text-text-muted">
                      Đang tìm nguyên liệu phù hợp...
                    </p>
                  ) : suggestionsError ? (
                    <p className="px-3 py-2.5 text-xs text-terracotta-ink">
                      {suggestionsError}
                    </p>
                  ) : suggestions.length === 0 ? (
                    <p className="px-3 py-2.5 text-xs text-text-muted">
                      {trimmedDraft
                        ? `Không thấy "${trimmedDraft}" trong danh mục chuẩn. Bạn vẫn có thể bấm "Thêm nguyên liệu" để tìm theo tên này.`
                        : "Hiện chưa có nguyên liệu gợi ý."}
                    </p>
                  ) : (
                    <ul className="space-y-1">
                      {suggestions.map((item) => {
                        const itemTerms = buildCatalogNormalizedTerms(item);
                        const alreadySelected = Boolean(
                          findDuplicateChip(selectedChips, itemTerms, item.id),
                        );
                        const matchedAlias = findMatchingAliasLabel(
                          item,
                          trimmedDraft,
                        );
                        return (
                          <li key={item.id} role="option" aria-selected={alreadySelected}>
                            <button
                              type="button"
                              onClick={() => addCatalogIngredient(item)}
                              className={cn(
                                "flex min-h-11 w-full items-center justify-between gap-3 rounded-[var(--radius-control)] px-3 py-2 text-left text-sm transition-colors",
                                alreadySelected
                                  ? "bg-surface-tint text-text-muted"
                                  : "text-text-primary hover:bg-sage-tint/60 focus-visible:outline-2 focus-visible:outline-terracotta",
                              )}
                            >
                              <div className="min-w-0">
                                <p className="truncate font-semibold">
                                  {item.name}
                                  {matchedAlias && (
                                    <span className="ml-1.5 text-xs font-medium text-sage-ink">
                                      (khớp &ldquo;{matchedAlias}&rdquo;)
                                    </span>
                                  )}
                                </p>
                                {item.aliases && item.aliases.length > 0 && (
                                  <p className="truncate text-xs text-text-muted">
                                    Tên khác: {item.aliases.join(", ")}
                                  </p>
                                )}
                              </div>
                              <span className="shrink-0 text-xs font-semibold text-sage-ink">
                                {alreadySelected ? "Đã chọn" : "+ Chọn"}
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

            <Button
              type="button"
              variant="outline"
              size="md"
              className="min-h-11 shrink-0"
              leftIcon={<Plus className="h-4 w-4" />}
              disabled={selectedChips.length >= MAX_SMART_SEARCH_INGREDIENTS}
              onClick={addFreeTextIngredient}
            >
              Thêm nguyên liệu
            </Button>
          </div>

          <p id={helperId} className="text-xs text-text-muted">
            Chọn từ danh sách gợi ý để chuẩn hóa tên vùng miền, hoặc gõ tên tự
            nhiên từ 2 ký tự trở lên rồi bấm Enter.
          </p>

          {inputError && (
            <p
              id={inputErrorId}
              role="alert"
              className="text-xs font-medium text-danger-ink"
            >
              {inputError}
            </p>
          )}
        </div>

        <div className="space-y-2 border-t border-border pt-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <p className="text-xs font-semibold text-text-primary">
              Danh sách nguyên liệu đang có
            </p>
            {selectedChips.length > 0 && (
              <Button
                type="button"
                variant="ghost"
                size="sm"
                className="min-h-11 text-text-muted hover:text-danger-ink"
                leftIcon={<Trash2 className="h-3.5 w-3.5" />}
                onClick={clearAllChips}
              >
                Xóa tất cả
              </Button>
            )}
          </div>

          {selectedChips.length > 0 ? (
            <ul
              aria-label="Nguyên liệu đã chọn để tìm kiếm thông minh"
              className="flex flex-wrap gap-2"
            >
              {selectedChips.map((chip) => (
                <li key={chip.chipKey}>
                  <span
                    className={cn(
                      "inline-flex min-h-11 items-center gap-2 rounded-full border px-3.5 py-1.5 text-sm font-medium",
                      chip.id
                        ? "border-sage/45 bg-sage-tint text-sage-ink"
                        : "border-border bg-surface-tint text-text-primary",
                    )}
                  >
                    <span>
                      {chip.label}
                      {chip.matchedAlias && (
                        <span className="ml-1 text-xs opacity-80">
                          (từ &ldquo;{chip.matchedAlias}&rdquo;)
                        </span>
                      )}
                    </span>
                    <button
                      type="button"
                      aria-label={`Xóa nguyên liệu ${chip.label}`}
                      onClick={() => removeChip(chip.chipKey)}
                      className="inline-flex h-7 w-7 items-center justify-center rounded-full text-current transition-colors hover:bg-danger-tint hover:text-danger-ink focus-visible:outline-2 focus-visible:outline-terracotta"
                    >
                      <X className="h-3.5 w-3.5" aria-hidden="true" />
                    </button>
                  </span>
                </li>
              ))}
            </ul>
          ) : (
            <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-3.5 py-3 text-xs text-text-muted">
              Chưa có nguyên liệu nào được chọn. Hãy chọn ít nhất 1 nguyên liệu
              để hệ thống gợi ý công thức nấu ăn phù hợp.
            </p>
          )}
        </div>

        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4">
          <Button
            type="button"
            variant="primary"
            size="md"
            className="min-h-11"
            isLoading={isSearching}
            loadingLabel="Đang tìm món phù hợp..."
            leftIcon={<Search className="h-4 w-4" />}
            onClick={handleSubmitSmartSearch}
          >
            Tìm món ngay
          </Button>

          <p className="text-xs text-text-muted">
            Tỷ lệ khớp chỉ tính các nguyên liệu{" "}
            <span className="font-semibold text-text-primary">bắt buộc</span>{" "}
            của công thức.
          </p>
        </div>
      </div>

      {searchError && (
        <div role="alert">
          <FeedbackBanner
            tone="error"
            title="Không thể tìm kiếm công thức theo nguyên liệu"
            message={searchError}
          />
        </div>
      )}

      {isSearching && !executedSearch && (
        <div
          aria-busy="true"
          aria-label="Đang tải kết quả gợi ý công thức theo nguyên liệu"
          className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3"
        >
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
        </div>
      )}

      {!isSearching && executedSearch && executedSearch.items.length === 0 && !searchError && (
        <EmptyState
          title="Chưa tìm thấy công thức phù hợp với nguyên liệu hiện có"
          description="Thử bổ sung thêm vài nguyên liệu cơ bản hoặc kiểm tra lại tên nguyên liệu vừa nhập."
          action={
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11"
              leftIcon={<RotateCcw className="h-4 w-4" />}
              onClick={clearAllChips}
            >
              Chọn lại nguyên liệu
            </Button>
          }
        />
      )}

      {!isSearching && searchError && !executedSearch && (
        <ErrorState
          title="Chưa thực hiện được tìm kiếm thông minh"
          message={searchError}
          action={
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11"
              onClick={handleSubmitSmartSearch}
            >
              Thử tìm lại
            </Button>
          }
        />
      )}

      {executedSearch && executedSearch.items.length > 0 && (
        <div className="space-y-6">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border pb-3">
            <p className="text-sm text-text-muted tabular-nums">
              Tìm thấy{" "}
              <span className="font-semibold text-text-primary">
                {currentMeta?.totalElements ?? executedSearch.items.length}
              </span>{" "}
              công thức phù hợp với:{" "}
              <span className="font-semibold text-text-primary">
                {executedSearch.searchedLabels.join(", ")}
              </span>
            </p>
            <p className="text-xs text-text-muted">
              Sắp xếp theo độ khớp nguyên liệu bắt buộc cao nhất.
            </p>
          </div>

          <div
            aria-busy={isSearching}
            className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3"
          >
            {executedSearch.items.map((item, index) => (
              <SmartSearchRecipeCard
                key={item.recipe.id}
                item={item}
                priorityImage={index < 3}
              />
            ))}
          </div>

          {currentMeta && currentTotalPages > 1 && (
            <div className="flex flex-col items-center justify-between gap-4 border-t border-border pt-6 sm:flex-row">
              <p className="text-sm text-text-muted tabular-nums">
                Trang{" "}
                <span className="font-semibold text-text-primary">
                  {currentMeta.page + 1}
                </span>{" "}
                / {currentTotalPages} &bull;{" "}
                <span className="font-semibold text-text-primary">
                  {currentMeta.totalElements}
                </span>{" "}
                công thức
              </p>

              <nav
                aria-label="Phân trang kết quả nguyên liệu trong tủ lạnh"
                className="flex flex-wrap items-center gap-2"
              >
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  disabled={isSearching || currentMeta.page <= 0}
                  leftIcon={<ChevronLeft className="h-4 w-4" />}
                  onClick={() =>
                    void runSmartSearch(
                      executedSearch.payload,
                      executedSearch.searchedLabels,
                      currentMeta.page - 1,
                    )
                  }
                >
                  Trang trước
                </Button>

                {visiblePages.map((pageIndex) => {
                  const isCurrent = pageIndex === currentMeta.page;
                  return (
                    <Button
                      key={pageIndex}
                      type="button"
                      variant={isCurrent ? "primary" : "outline"}
                      size="sm"
                      className="min-h-11 min-w-11 tabular-nums"
                      aria-current={isCurrent ? "page" : undefined}
                      disabled={isSearching}
                      onClick={() =>
                        void runSmartSearch(
                          executedSearch.payload,
                          executedSearch.searchedLabels,
                          pageIndex,
                        )
                      }
                    >
                      {pageIndex + 1}
                    </Button>
                  );
                })}

                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  disabled={
                    isSearching ||
                    !currentMeta.hasNext ||
                    currentMeta.page + 1 >= currentTotalPages
                  }
                  rightIcon={<ChevronRight className="h-4 w-4" />}
                  onClick={() =>
                    void runSmartSearch(
                      executedSearch.payload,
                      executedSearch.searchedLabels,
                      currentMeta.page + 1,
                    )
                  }
                >
                  Trang sau
                </Button>
              </nav>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
