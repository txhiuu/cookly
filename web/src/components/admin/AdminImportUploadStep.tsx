"use client";

import {
  Archive,
  Download,
  FileSpreadsheet,
  FolderArchive,
  Info,
  Trash2,
  Upload,
} from "lucide-react";
import { useId, useRef, useState, type DragEvent } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Heading, Text } from "@/components/ui/typography";
import {
  formatImportFileSize,
  IMPORT_MAX_ARCHIVE_BYTES,
  IMPORT_MAX_RECIPES_PER_BATCH,
  IMPORT_REQUIRED_SHEETS,
  IMPORT_REQUIRED_WORKBOOK_FILENAME,
  mapImportApiError,
  type MappedImportError,
  validateImportArchiveFile,
} from "@/features/admin/admin-imports-api";
import { cn } from "@/lib/cn";

export interface AdminImportUploadStepProps {
  selectedFile: File | null;
  onSelectFile: (file: File | null) => void;
  onStartPreview: (file: File) => void;
  isUploading: boolean;
  uploadProgress: number | null;
  uploadError: unknown;
  isDownloadingTemplate: boolean;
  templateError: unknown;
  onDownloadTemplate: () => void;
  hasActiveBatch: boolean;
  onBackToActiveBatch: () => void;
}

export function AdminImportUploadStep({
  selectedFile,
  onSelectFile,
  onStartPreview,
  isUploading,
  uploadProgress,
  uploadError,
  isDownloadingTemplate,
  templateError,
  onDownloadTemplate,
  hasActiveBatch,
  onBackToActiveBatch,
}: AdminImportUploadStepProps) {
  const inputId = useId();
  const helperId = useId();
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const [isDragging, setIsDragging] = useState(false);

  const clientCheck = selectedFile
    ? validateImportArchiveFile(selectedFile)
    : null;
  const mappedUploadError: MappedImportError | null = uploadError
    ? mapImportApiError(uploadError, "upload")
    : null;
  const mappedTemplateError: MappedImportError | null = templateError
    ? mapImportApiError(templateError, "template")
    : null;

  const canSubmitPreview =
    Boolean(selectedFile) && Boolean(clientCheck?.ok) && !isUploading;

  function handleFilePicked(files: FileList | null | undefined) {
    if (!files || files.length === 0) {
      return;
    }
    const nextFile = files[0] ?? null;
    onSelectFile(nextFile);
  }

  function handleClearSelection() {
    onSelectFile(null);
    if (fileInputRef.current) {
      fileInputRef.current.value = "";
    }
  }

  function handleDragOver(event: DragEvent<HTMLDivElement>) {
    event.preventDefault();
    event.stopPropagation();
    if (!isUploading) {
      setIsDragging(true);
    }
  }

  function handleDragLeave(event: DragEvent<HTMLDivElement>) {
    event.preventDefault();
    event.stopPropagation();
    setIsDragging(false);
  }

  function handleDrop(event: DragEvent<HTMLDivElement>) {
    event.preventDefault();
    event.stopPropagation();
    setIsDragging(false);
    if (isUploading) {
      return;
    }
    const files = event.dataTransfer?.files;
    if (files && files.length > 1) {
      // Surface the first file while letting admin know single ZIP is enforced
      onSelectFile(files[0]);
      return;
    }
    handleFilePicked(files);
  }

  const effectiveProgress =
    typeof uploadProgress === "number" ? uploadProgress : 0;

  return (
    <div className="grid grid-cols-1 gap-6 lg:grid-cols-12">
      {/* Main ZIP Upload Card */}
      <Card variant="elevated" className="lg:col-span-7">
        <CardContent className="space-y-5 p-5 sm:p-6">
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <Badge variant="sage" className="mb-2">
                Pha 1 • Kiểm tra không ghi dữ liệu
              </Badge>
              <Heading variant="h2" as="h2" className="text-xl">
                Tải lên gói nén ZIP để kiểm tra Preview
              </Heading>
              <Text variant="body-sm" className="mt-1 text-text-secondary">
                Bước này giải nén an toàn trên máy chủ và đối chiếu 4 sheet cùng
                thư mục ảnh. Chưa ghi bất kỳ công thức hay ảnh nào lên hệ thống
                cho tới khi bạn Xác nhận ở Bước 3.
              </Text>
            </div>
            {hasActiveBatch && (
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-11 shrink-0"
                onClick={onBackToActiveBatch}
              >
                Quay lại đợt đang xem
              </Button>
            )}
          </div>

          {/* Dropzone */}
          <div
            onDragOver={handleDragOver}
            onDragLeave={handleDragLeave}
            onDrop={handleDrop}
            className={cn(
              "rounded-[var(--radius-card)] border-2 border-dashed p-5 text-center transition-colors sm:p-7",
              isDragging
                ? "border-terracotta bg-terracotta-tint/40"
                : selectedFile && clientCheck && !clientCheck.ok
                  ? "border-danger/60 bg-danger-tint/30"
                  : selectedFile && clientCheck?.ok
                    ? "border-sage bg-sage-tint/35"
                    : "border-border bg-surface-tint/60 hover:border-sage/70",
            )}
          >
            <input
              ref={fileInputRef}
              id={inputId}
              type="file"
              accept=".zip,application/zip,application/x-zip-compressed"
              disabled={isUploading}
              aria-describedby={helperId}
              onChange={(event) => handleFilePicked(event.target.files)}
              className="sr-only"
            />

            <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-full border border-border bg-surface text-sage-ink shadow-soft">
              <FolderArchive className="h-6 w-6" aria-hidden="true" />
            </div>

            <p className="mt-3 text-base font-semibold text-text-primary">
              Kéo thả tệp{" "}
              <code className="rounded bg-surface px-1.5 py-0.5 text-sm">
                cookly_recipes_import.zip
              </code>{" "}
              vào đây
            </p>
            <p
              id={helperId}
              className="mt-1.5 text-xs leading-relaxed text-text-muted sm:text-sm"
            >
              Chỉ chấp nhận 1 tệp <strong>.zip</strong> (tối đa{" "}
              {formatImportFileSize(IMPORT_MAX_ARCHIVE_BYTES)}, tối đa{" "}
              {IMPORT_MAX_RECIPES_PER_BATCH} công thức/đợt). Bên trong bắt buộc
              có{" "}
              <code className="font-mono">{IMPORT_REQUIRED_WORKBOOK_FILENAME}</code>{" "}
              và thư mục <code className="font-mono">images/</code> (nếu có ảnh).
            </p>

            <div className="mt-4 flex flex-wrap items-center justify-center gap-3">
              <label
                htmlFor={inputId}
                tabIndex={isUploading ? -1 : 0}
                onKeyDown={(event) => {
                  if (
                    !isUploading &&
                    (event.key === "Enter" || event.key === " ")
                  ) {
                    event.preventDefault();
                    fileInputRef.current?.click();
                  }
                }}
                className={cn(
                  "inline-flex min-h-11 cursor-pointer items-center justify-center gap-2 rounded-[var(--radius-control)] border border-border bg-surface px-5 py-2.5 text-sm font-semibold text-text-primary shadow-soft transition-colors hover:bg-surface-tint focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta",
                  isUploading && "pointer-events-none opacity-60",
                )}
              >
                <Upload className="h-4 w-4" aria-hidden="true" />
                <span>
                  {selectedFile ? "Chọn gói ZIP khác" : "Chọn tệp .zip từ máy"}
                </span>
              </label>

              {selectedFile && !isUploading && (
                <Button
                  type="button"
                  variant="ghost"
                  size="md"
                  className="min-h-11 text-text-secondary"
                  leftIcon={<Trash2 className="h-4 w-4" />}
                  onClick={handleClearSelection}
                >
                  Bỏ chọn tệp
                </Button>
              )}
            </div>
          </div>

          {/* Selected file summary */}
          {selectedFile && (
            <div className="flex flex-col gap-3 rounded-[var(--radius-control)] border border-border bg-surface-tint px-4 py-3 sm:flex-row sm:items-center sm:justify-between">
              <div className="flex min-w-0 items-center gap-3">
                <Archive
                  className="h-5 w-5 shrink-0 text-sage-ink"
                  aria-hidden="true"
                />
                <div className="min-w-0">
                  <p className="truncate text-sm font-semibold text-text-primary">
                    {selectedFile.name}
                  </p>
                  <p className="text-xs text-text-muted tabular-nums">
                    Dung lượng: {formatImportFileSize(selectedFile.size)}
                  </p>
                </div>
              </div>
              <Badge
                variant={clientCheck?.ok ? "sage" : "danger"}
                className="shrink-0 self-start sm:self-center"
              >
                {clientCheck?.ok ? "Đúng định dạng .zip" : "Chưa đạt điều kiện"}
              </Badge>
            </div>
          )}

          {selectedFile && clientCheck && !clientCheck.ok && (
            <FeedbackBanner
              tone="error"
              title="Tệp đã chọn chưa đúng quy cách Backend"
              message={
                clientCheck.errorMessage ??
                "Vui lòng chọn một gói nén .zip hợp lệ."
              }
            />
          )}

          {isUploading && (
            <div className="space-y-2 rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint/50 p-4">
              <div className="flex items-center justify-between gap-2 text-xs font-semibold text-sage-ink">
                <span>
                  Đang tải gói ZIP lên và chạy kiểm tra cấu trúc 4 sheet...
                </span>
                <span className="tabular-nums">{effectiveProgress}%</span>
              </div>
              <div
                role="progressbar"
                aria-label="Tiến độ tải lên và kiểm tra Preview"
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={effectiveProgress}
                className="h-2.5 w-full overflow-hidden rounded-full bg-surface"
              >
                <div
                  className="h-full rounded-full bg-action-primary transition-all duration-150"
                  style={{ width: `${Math.max(effectiveProgress, 6)}%` }}
                />
              </div>
            </div>
          )}

          {mappedUploadError && (
            <FeedbackBanner
              tone={mappedUploadError.isRateLimited ? "warning" : "error"}
              title={mappedUploadError.title}
              message={`${mappedUploadError.message} (Mã lỗi: ${mappedUploadError.errorCode})`}
            />
          )}

          <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-4">
            <p className="text-xs text-text-muted">
              Công thức mới và cập nhật sẽ vào{" "}
              <code className="font-mono font-semibold text-text-primary">
                DRAFT
              </code>{" "}
              hoặc{" "}
              <code className="font-mono font-semibold text-text-primary">
                PENDING_REVIEW
              </code>{" "}
              để kiểm duyệt.
            </p>
            <Button
              type="button"
              variant="primary"
              size="md"
              className="min-h-11 w-full sm:w-auto"
              isLoading={isUploading}
              loadingLabel="Đang kiểm tra Preview..."
              disabled={!canSubmitPreview}
              leftIcon={<Upload className="h-4 w-4" />}
              onClick={() => {
                if (selectedFile && canSubmitPreview) {
                  onStartPreview(selectedFile);
                }
              }}
            >
              Tải lên &amp; Kiểm tra Preview
            </Button>
          </div>
        </CardContent>
      </Card>

      {/* Official Template & Package Guide */}
      <aside aria-label="Tệp mẫu Excel và hướng dẫn đóng gói ZIP" className="space-y-4 lg:col-span-5">
        <Card variant="elevated">
          <CardContent className="space-y-4 p-5">
            <div className="flex items-start gap-3">
              <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint text-sage-ink">
                <FileSpreadsheet className="h-5 w-5" aria-hidden="true" />
              </div>
              <div>
                <Heading variant="h3" as="h3" className="text-lg">
                  Tệp mẫu chuẩn Cookly (.xlsx)
                </Heading>
                <Text variant="body-sm" className="mt-1 text-text-secondary">
                  Tải workbook mẫu được sinh trực tiếp từ Backend với đầy đủ 4
                  sheet chuẩn và dữ liệu minh họa không chứa macro/công thức.
                </Text>
              </div>
            </div>

            {mappedTemplateError && (
              <FeedbackBanner
                tone="error"
                title={mappedTemplateError.title}
                message={mappedTemplateError.message}
              />
            )}

            <Button
              type="button"
              variant="secondary"
              size="md"
              fullWidth
              className="min-h-11"
              isLoading={isDownloadingTemplate}
              loadingLabel="Đang tải tệp mẫu..."
              leftIcon={<Download className="h-4 w-4" />}
              onClick={onDownloadTemplate}
            >
              Tải tệp mẫu chuẩn (.xlsx)
            </Button>

            <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5 text-xs leading-relaxed text-text-secondary">
              <p className="font-semibold text-text-primary">
                Cấu trúc bắt buộc trong gói .zip:
              </p>
              <pre className="mt-2 overflow-x-auto font-mono text-[11px] leading-5 text-text-primary">
{`cookly_recipes_import.zip
├── ${IMPORT_REQUIRED_WORKBOOK_FILENAME}
└── images/
    ├── pho-bo.jpg
    └── pho-bo-step-01.jpg`}
              </pre>
            </div>
          </CardContent>
        </Card>

        <Card variant="tint">
          <CardContent className="space-y-3 p-5 text-xs leading-relaxed text-text-secondary">
            <div className="flex items-center gap-2 font-semibold text-text-primary">
              <Info className="h-4 w-4 text-sage-ink" aria-hidden="true" />
              <span>Quy tắc quan trọng khi soạn 4 sheet</span>
            </div>
            <ul className="list-disc space-y-1.5 pl-4">
              <li>
                Workbook phải có đúng 4 sheet:{" "}
                <strong className="text-text-primary">
                  {IMPORT_REQUIRED_SHEETS.join(", ")}
                </strong>
                .
              </li>
              <li>
                Không sử dụng công thức Excel ({"="}SUM…), macro (.xlsm) hay
                đường dẫn ngoài.
              </li>
              <li>
                <code className="font-mono text-text-primary">import_status</code>{" "}
                chỉ nhận <code className="font-mono">DRAFT</code> hoặc{" "}
                <code className="font-mono">PENDING_REVIEW</code>. Nếu cập nhật
                một món đang <code className="font-mono">PUBLISHED</code>, bắt
                buộc khai báo rõ <code className="font-mono">import_status</code>
                .
              </li>
              <li>
                Ảnh khai báo trong <code className="font-mono">RecipeImages</code>{" "}
                phải là tệp JPEG, PNG hoặc WebP thực tế nằm trong thư mục{" "}
                <code className="font-mono">images/</code> của chính gói ZIP.
              </li>
            </ul>
          </CardContent>
        </Card>
      </aside>
    </div>
  );
}
