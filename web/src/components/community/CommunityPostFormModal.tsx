"use client";

import {
  ArrowLeft,
  ArrowRight,
  ImagePlus,
  Loader2,
  Trash2,
  UploadCloud,
  X,
} from "lucide-react";
import {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type ChangeEvent,
  type FormEvent,
  type RefObject,
} from "react";
import {
  isTopActiveOverlay,
  pushActiveOverlay,
  removeActiveOverlay,
  trapOverlayFocus,
} from "@/components/admin/overlay-stack";
import { Button } from "@/components/ui/button";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Input } from "@/components/ui/input";
import { SearchInput } from "@/components/ui/search-input";
import { Select } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import {
  MAX_COMMUNITY_POST_CONTENT_LENGTH,
  MAX_COMMUNITY_POST_IMAGES,
  MAX_COMMUNITY_POST_TITLE_LENGTH,
  type CommunityPostResponse,
} from "@/features/community/types";
import {
  useCreateCommunityPostMutation,
  usePublishedRecipesForCommunityQuery,
  useUpdateCommunityPostMutation,
} from "@/features/community/use-community-query";
import {
  discardStagedMediaImage,
  uploadCommunityPostImageToStaging,
} from "@/features/media/media-api";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";

interface DraftCommunityImage {
  localId: string;
  assetId: string | null;
  publicId: string;
  imageUrl: string;
  isNewUpload: boolean;
}

export interface CommunityPostFormModalProps {
  isOpen: boolean;
  mode: "create" | "edit";
  initialRecipeId?: string | null;
  initialPost?: CommunityPostResponse | null;
  returnFocusRef?: RefObject<HTMLElement | null>;
  onClose: () => void;
  onSaved?: (post: CommunityPostResponse) => void;
  onConflictReload?: () => void;
}

export function CommunityPostFormModal({
  isOpen,
  mode,
  initialRecipeId = null,
  initialPost = null,
  returnFocusRef,
  onClose,
  onSaved,
  onConflictReload,
}: CommunityPostFormModalProps) {
  const titleId = useId();
  const recipeSearchId = useId();
  const recipeSelectId = useId();
  const postTitleId = useId();
  const postContentId = useId();
  const fileInputId = useId();
  const panelRef = useRef<HTMLDivElement | null>(null);
  const closeBtnRef = useRef<HTMLButtonElement | null>(null);
  const fallbackReturnFocusRef = useRef<HTMLElement | null>(null);
  const overlayTokenRef = useRef<symbol | null>(null);

  const [recipeSearchInput, setRecipeSearchInput] = useState("");
  const [debouncedRecipeQuery, setDebouncedRecipeQuery] = useState("");
  const [selectedRecipeId, setSelectedRecipeId] = useState(
    initialPost?.recipeId ?? initialRecipeId ?? "",
  );
  const [title, setTitle] = useState(initialPost?.title ?? "");
  const [content, setContent] = useState(initialPost?.content ?? "");
  const [images, setImages] = useState<DraftCommunityImage[]>(() =>
    mode === "edit" && initialPost
      ? [...initialPost.images]
          .sort((a, b) => a.displayOrder - b.displayOrder)
          .map((img, idx) => ({
            localId: img.id || `existing-${idx}`,
            assetId: null,
            publicId: img.cloudinaryPublicId,
            imageUrl: img.imageUrl,
            isNewUpload: false,
          }))
      : [],
  );

  const [uploadProgress, setUploadProgress] = useState<number | null>(null);
  const [isUploading, setIsUploading] = useState(false);
  const [mediaError, setMediaError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [versionConflict, setVersionConflict] = useState(false);

  const createMutation = useCreateCommunityPostMutation();
  const updateMutation = useUpdateCommunityPostMutation(initialPost?.id ?? "");
  const isSubmitting = createMutation.isPending || updateMutation.isPending;

  const isBusyRef = useRef(isSubmitting || isUploading);
  const imagesRef = useRef(images);
  const onCloseRef = useRef(onClose);

  useEffect(() => {
    isBusyRef.current = isSubmitting || isUploading;
    imagesRef.current = images;
    onCloseRef.current = onClose;
  }, [images, isSubmitting, isUploading, onClose]);

  useEffect(() => {
    if (mode !== "create" || !isOpen) {
      return;
    }
    const timer = window.setTimeout(() => {
      setDebouncedRecipeQuery(recipeSearchInput.trim());
    }, 250);
    return () => window.clearTimeout(timer);
  }, [isOpen, mode, recipeSearchInput]);

  const recipesQuery = usePublishedRecipesForCommunityQuery(
    debouncedRecipeQuery || undefined,
    { enabled: isOpen && mode === "create" },
  );

  const recipesList = useMemo(() => recipesQuery.data ?? [], [recipesQuery.data]);
  const effectiveRecipeId =
    selectedRecipeId || initialRecipeId || recipesList[0]?.id || "";

  const cleanupUnsavedStagedAssets = useCallback(() => {
    const newUploads = imagesRef.current.filter(
      (img) => img.isNewUpload && img.assetId,
    );
    for (const img of newUploads) {
      if (img.assetId) {
        void discardStagedMediaImage(img.assetId).catch(() => {
          // Best-effort staged image cleanup; Backend TTL scheduler also reclaims stale staged media.
        });
      }
    }
  }, []);

  const handleCloseCancel = useCallback(() => {
    if (isBusyRef.current) {
      return;
    }
    cleanupUnsavedStagedAssets();
    onCloseRef.current();
  }, [cleanupUnsavedStagedAssets]);

  useEffect(() => {
    if (!isOpen) {
      if (overlayTokenRef.current) {
        removeActiveOverlay(overlayTokenRef.current);
        overlayTokenRef.current = null;
      }
      const focusTarget =
        returnFocusRef?.current ?? fallbackReturnFocusRef.current;
      fallbackReturnFocusRef.current = null;
      if (focusTarget && focusTarget.isConnected) {
        focusTarget.focus();
      }
      return;
    }

    if (
      !returnFocusRef?.current &&
      document.activeElement instanceof HTMLElement
    ) {
      fallbackReturnFocusRef.current = document.activeElement;
    }

    const token = Symbol("CommunityPostFormModal");
    overlayTokenRef.current = token;
    pushActiveOverlay(token);
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    const focusTimer = window.setTimeout(() => {
      closeBtnRef.current?.focus();
    }, 0);

    const handleKeyDown = (event: KeyboardEvent) => {
      if (!isTopActiveOverlay(token)) {
        return;
      }
      if (event.key === "Escape") {
        if (!isBusyRef.current) {
          event.preventDefault();
          handleCloseCancel();
        }
        return;
      }
      if (event.key === "Tab" && panelRef.current) {
        trapOverlayFocus(event, panelRef.current);
      }
    };

    window.addEventListener("keydown", handleKeyDown);
    return () => {
      window.clearTimeout(focusTimer);
      window.removeEventListener("keydown", handleKeyDown);
      document.body.style.overflow = prevOverflow;
      if (overlayTokenRef.current) {
        removeActiveOverlay(overlayTokenRef.current);
        overlayTokenRef.current = null;
      }
    };
  }, [handleCloseCancel, isOpen, returnFocusRef]);

  if (!isOpen) {
    return null;
  }

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const selectedFiles = Array.from(event.target.files ?? []);
    event.target.value = "";
    if (selectedFiles.length === 0) {
      return;
    }

    const remainingSlots = MAX_COMMUNITY_POST_IMAGES - images.length;
    if (remainingSlots <= 0) {
      setMediaError(
        `Mỗi bài chia sẻ chỉ được đính kèm tối đa ${MAX_COMMUNITY_POST_IMAGES} ảnh.`,
      );
      return;
    }

    const filesToUpload = selectedFiles.slice(0, remainingSlots);
    if (selectedFiles.length > remainingSlots) {
      setMediaError(
        `Chỉ thêm được tối đa ${MAX_COMMUNITY_POST_IMAGES} ảnh. Đã lấy ${remainingSlots} ảnh đầu tiên.`,
      );
    } else {
      setMediaError(null);
    }

    setIsUploading(true);
    try {
      for (const file of filesToUpload) {
        setUploadProgress(0);
        const uploaded = await uploadCommunityPostImageToStaging(file, {
          onUploadProgress: (pct) => setUploadProgress(pct),
        });
        setImages((prev) => {
          if (prev.length >= MAX_COMMUNITY_POST_IMAGES) {
            void discardStagedMediaImage(uploaded.assetId).catch(() => {});
            return prev;
          }
          if (prev.some((item) => item.publicId === uploaded.publicId)) {
            return prev;
          }
          return [
            ...prev,
            {
              localId: `staged-${uploaded.assetId}`,
              assetId: uploaded.assetId,
              publicId: uploaded.publicId,
              imageUrl: uploaded.imageUrl,
              isNewUpload: true,
            },
          ];
        });
      }
    } catch (err) {
      setMediaError(getUserFriendlyErrorMessage(err));
    } finally {
      setIsUploading(false);
      setUploadProgress(null);
    }
  };

  const handleRemoveImage = async (index: number) => {
    const target = images[index];
    if (!target || isSubmitting || isUploading) {
      return;
    }
    setImages((prev) => prev.filter((_, idx) => idx !== index));
    setMediaError(null);

    if (target.isNewUpload && target.assetId) {
      void discardStagedMediaImage(target.assetId).catch(() => {
        // Non-fatal cleanup
      });
    }
  };

  const handleMoveImage = (index: number, direction: -1 | 1) => {
    const nextIdx = index + direction;
    if (nextIdx < 0 || nextIdx >= images.length) {
      return;
    }
    setImages((prev) => {
      const copy = [...prev];
      const [moved] = copy.splice(index, 1);
      copy.splice(nextIdx, 0, moved);
      return copy;
    });
  };

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isSubmitting || isUploading) {
      return;
    }

    if (mode === "create" && !effectiveRecipeId) {
      setFormError("Vui lòng chọn một công thức đã xuất bản.");
      return;
    }

    const titleErr = validatePlainTextInput(title, {
      fieldLabel: "Tiêu đề bài chia sẻ",
      required: false,
      maxLength: MAX_COMMUNITY_POST_TITLE_LENGTH,
    });
    if (titleErr) {
      setFormError(titleErr);
      return;
    }

    const contentErr = validatePlainTextInput(content, {
      fieldLabel: "Nội dung chia sẻ",
      required: true,
      maxLength: MAX_COMMUNITY_POST_CONTENT_LENGTH,
    });
    if (contentErr) {
      setFormError(contentErr);
      return;
    }

    setFormError(null);
    setVersionConflict(false);

    const serializedImages = images.map((img, idx) => ({
      publicId: img.publicId,
      imageUrl: img.imageUrl,
      displayOrder: idx,
    }));

    try {
      const saved =
        mode === "create"
          ? await createMutation.mutateAsync({
              recipeId: effectiveRecipeId,
              title: title.trim() || null,
              content: content.trim(),
              images: serializedImages,
            })
          : await updateMutation.mutateAsync({
              title: title.trim() || null,
              content: content.trim(),
              images: serializedImages,
              version: initialPost?.version ?? 0,
            });
      onSaved?.(saved);
      onClose();
    } catch (err) {
      const apiErr = normalizeApiError(err);
      if (
        apiErr.errorCode ===
        BACKEND_ERROR_CODES.COMMUNITY_POST_VERSION_CONFLICT
      ) {
        setVersionConflict(true);
      }
      setFormError(getUserFriendlyErrorMessage(err));
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-text-primary/45 p-4 backdrop-blur-[2px]"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !isSubmitting && !isUploading) {
          handleCloseCancel();
        }
      }}
    >
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className="flex max-h-[92vh] w-full max-w-2xl flex-col overflow-hidden rounded-[var(--radius-panel)] border border-border bg-surface shadow-elevated"
      >
        <div className="flex items-start justify-between gap-3 border-b border-border px-5 py-4 sm:px-6">
          <div>
            <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
              OPD-01 · Góc Thành Phẩm Cộng Đồng
            </p>
            <h2
              id={titleId}
              className="mt-0.5 font-serif text-xl font-semibold text-text-primary"
            >
              {mode === "create"
                ? "Chia sẻ thành phẩm nấu ăn"
                : "Chỉnh sửa bài chia sẻ"}
            </h2>
          </div>

          <button
            ref={closeBtnRef}
            type="button"
            disabled={isSubmitting || isUploading}
            aria-label="Đóng biểu mẫu bài chia sẻ"
            onClick={handleCloseCancel}
            className="inline-flex h-11 w-11 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-transparent text-text-muted transition-colors hover:border-border hover:bg-surface-tint hover:text-text-primary disabled:opacity-50"
          >
            <X className="h-5 w-5" aria-hidden="true" />
          </button>
        </div>

        <form
          onSubmit={handleSubmit}
          className="flex-1 space-y-4 overflow-y-auto px-5 py-4 sm:px-6"
          noValidate
        >
          {formError && (
            <FeedbackBanner
              tone="error"
              title={
                versionConflict
                  ? "Phiên bản bài viết đã thay đổi (409)"
                  : "Không thể lưu bài chia sẻ"
              }
              message={formError}
              action={
                versionConflict && onConflictReload ? (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    onClick={onConflictReload}
                  >
                    Tải lại phiên bản mới nhất
                  </Button>
                ) : undefined
              }
            />
          )}

          {mode === "create" ? (
            <div className="space-y-2.5 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
              <div className="space-y-1.5">
                <label
                  htmlFor={recipeSearchId}
                  className="block text-xs font-medium text-text-muted"
                >
                  Tìm nhanh công thức đã xuất bản
                </label>
                <SearchInput
                  id={recipeSearchId}
                  value={recipeSearchInput}
                  onChange={(event) => setRecipeSearchInput(event.target.value)}
                  onClear={() => setRecipeSearchInput("")}
                  placeholder="Nhập tên công thức (ví dụ: Phở bò, Bún chả)..."
                />
              </div>

              <div className="space-y-1.5">
                <label
                  htmlFor={recipeSelectId}
                  className="block text-sm font-medium text-text-primary"
                >
                  Công thức gắn kèm (PUBLISHED){" "}
                  <span className="text-danger">*</span>
                </label>
                <Select
                  id={recipeSelectId}
                  value={effectiveRecipeId}
                  disabled={isSubmitting || recipesQuery.isLoading}
                  onChange={(event) => {
                    setSelectedRecipeId(event.target.value);
                    setFormError(null);
                  }}
                >
                  <option value="">-- Chọn công thức --</option>
                  {initialRecipeId &&
                    !recipesList.some((r) => r.id === initialRecipeId) && (
                      <option value={initialRecipeId}>
                        Công thức đang lọc ({initialRecipeId})
                      </option>
                    )}
                  {recipesList.map((recipe) => (
                    <option key={recipe.id} value={recipe.id}>
                      {recipe.title}
                    </option>
                  ))}
                </Select>
                {recipesQuery.isLoading && (
                  <p className="text-xs text-text-muted">
                    Đang tải danh sách công thức đã xuất bản...
                  </p>
                )}
              </div>
            </div>
          ) : (
            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-4 py-3 text-sm">
              <span className="text-xs font-medium text-text-muted">
                Công thức liên kết (cố định):
              </span>
              <p className="mt-0.5 font-semibold text-text-primary">
                {initialPost?.recipeTitle ?? "—"}
              </p>
            </div>
          )}

          <div className="space-y-1.5">
            <div className="flex items-center justify-between gap-2">
              <label
                htmlFor={postTitleId}
                className="block text-sm font-medium text-text-primary"
              >
                Tiêu đề ngắn (tùy chọn)
              </label>
              <span className="text-xs text-text-muted tabular-nums">
                {title.length}/{MAX_COMMUNITY_POST_TITLE_LENGTH}
              </span>
            </div>
            <Input
              id={postTitleId}
              value={title}
              maxLength={MAX_COMMUNITY_POST_TITLE_LENGTH}
              disabled={isSubmitting}
              placeholder="Ví dụ: Nồi nước dùng đầu tiên cuối tuần tròn vị"
              onChange={(event) => {
                setTitle(event.target.value);
                setFormError(null);
              }}
            />
          </div>

          <div className="space-y-1.5">
            <div className="flex items-center justify-between gap-2">
              <label
                htmlFor={postContentId}
                className="block text-sm font-medium text-text-primary"
              >
                Chia sẻ trải nghiệm bếp nhà <span className="text-danger">*</span>
              </label>
              <span className="text-xs text-text-muted tabular-nums">
                {content.length}/{MAX_COMMUNITY_POST_CONTENT_LENGTH}
              </span>
            </div>
            <Textarea
              id={postContentId}
              rows={4}
              value={content}
              maxLength={MAX_COMMUNITY_POST_CONTENT_LENGTH}
              invalid={Boolean(formError && !content.trim())}
              disabled={isSubmitting}
              placeholder="Chia sẻ cảm nhận khi nấu theo công thức, mẹo nhỏ hoặc gia vị bạn điều chỉnh (không HTML)..."
              onChange={(event) => {
                setContent(event.target.value);
                setFormError(null);
              }}
            />
          </div>

          <div className="space-y-3 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <p className="text-sm font-semibold text-text-primary">
                  Ảnh thành phẩm ({images.length}/{MAX_COMMUNITY_POST_IMAGES})
                </p>
                <p className="text-xs text-text-muted">
                  Tối đa 4 ảnh JPEG/PNG/WebP (&le; 5 MB/ảnh). Ảnh tải lên được
                  gỡ EXIF tự động qua Cloudinary staging.
                </p>
              </div>

              <label
                htmlFor={fileInputId}
                className="inline-flex min-h-11 cursor-pointer items-center gap-2 rounded-[var(--radius-control)] border border-border bg-surface px-3.5 py-2 text-sm font-medium text-text-primary transition-colors hover:border-sage"
              >
                {isUploading ? (
                  <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" />
                ) : (
                  <ImagePlus className="h-4 w-4 text-sage-ink" aria-hidden="true" />
                )}
                <span>{isUploading ? "Đang tải..." : "Thêm ảnh"}</span>
                <input
                  id={fileInputId}
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  multiple
                  disabled={
                    isSubmitting ||
                    isUploading ||
                    images.length >= MAX_COMMUNITY_POST_IMAGES
                  }
                  className="sr-only"
                  onChange={(event) => void handleFileChange(event)}
                />
              </label>
            </div>

            {isUploading && uploadProgress !== null && (
              <div className="space-y-1">
                <div className="flex items-center gap-2 text-xs text-sage-ink tabular-nums">
                  <UploadCloud className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Đang tải ảnh lên staging... {uploadProgress}%</span>
                </div>
                <div className="h-2 w-full overflow-hidden rounded-full bg-border">
                  <div
                    className="h-full rounded-full bg-sage transition-all"
                    style={{ width: `${uploadProgress}%` }}
                  />
                </div>
              </div>
            )}

            {mediaError && (
              <FeedbackBanner tone="error" message={mediaError} />
            )}

            {images.length === 0 ? (
              <p className="text-xs italic text-text-muted">
                Chưa chọn ảnh nào (bài viết có thể đăng chỉ với nội dung chữ hoặc
                kèm tối đa 4 ảnh).
              </p>
            ) : (
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                {images.map((img, index) => (
                  <div
                    key={img.localId}
                    className="space-y-2 rounded-[var(--radius-control)] border border-border bg-surface p-2"
                  >
                    <CloudinaryImage
                      src={img.imageUrl}
                      alt={`Ảnh thành phẩm ${index + 1}`}
                      aspectRatio="4/3"
                      sizes="160px"
                    />
                    <div className="flex items-center justify-between gap-1">
                      <span className="text-[11px] font-medium text-text-muted tabular-nums">
                        #{index + 1}
                      </span>
                      <div className="flex items-center gap-1">
                        <button
                          type="button"
                          disabled={index === 0 || isSubmitting || isUploading}
                          aria-label={`Di chuyển ảnh ${index + 1} sang trái`}
                          onClick={() => handleMoveImage(index, -1)}
                          className="inline-flex h-8 w-8 items-center justify-center rounded border border-border text-text-muted hover:bg-surface-tint disabled:opacity-40"
                        >
                          <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
                        </button>
                        <button
                          type="button"
                          disabled={
                            index === images.length - 1 ||
                            isSubmitting ||
                            isUploading
                          }
                          aria-label={`Di chuyển ảnh ${index + 1} sang phải`}
                          onClick={() => handleMoveImage(index, 1)}
                          className="inline-flex h-8 w-8 items-center justify-center rounded border border-border text-text-muted hover:bg-surface-tint disabled:opacity-40"
                        >
                          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                        </button>
                        <button
                          type="button"
                          disabled={isSubmitting || isUploading}
                          aria-label={`Gỡ ảnh ${index + 1}`}
                          onClick={() => void handleRemoveImage(index)}
                          className="inline-flex h-8 w-8 items-center justify-center rounded border border-danger/30 text-danger-ink hover:bg-danger-tint disabled:opacity-40"
                        >
                          <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                        </button>
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="flex flex-wrap items-center justify-end gap-2.5 border-t border-border pt-4">
            <Button
              type="button"
              variant="outline"
              disabled={isSubmitting || isUploading}
              onClick={handleCloseCancel}
              className="min-h-11"
            >
              Hủy
            </Button>
            <Button
              type="submit"
              variant="primary"
              disabled={isUploading}
              isLoading={isSubmitting}
              loadingLabel={
                mode === "create" ? "Đang đăng bài..." : "Đang lưu..."
              }
              className="min-h-11"
            >
              {mode === "create" ? "Đăng thành phẩm" : "Lưu thay đổi"}
            </Button>
          </div>
        </form>
      </div>
    </div>
  );
}
