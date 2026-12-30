"use client";

import { AlertTriangle, Check, Copy, RefreshCw } from "lucide-react";
import { useRef, useState } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { Button } from "@/components/ui/button";
import type { AdminUpdateRecipePayload } from "@/features/admin/types";

export interface AdminRecipeConflictState {
  serverMessage: string;
  attemptedVersion: number;
  unsavedPayloadJson: string;
  unsavedPayloadPreview: AdminUpdateRecipePayload;
}

export interface AdminRecipeConflictPanelProps {
  conflict: AdminRecipeConflictState;
  isReloading: boolean;
  onConfirmReloadLatest: () => Promise<void> | void;
  onAnnounce: (message: string) => void;
}

export function AdminRecipeConflictPanel({
  conflict,
  isReloading,
  onConfirmReloadLatest,
  onAnnounce,
}: AdminRecipeConflictPanelProps) {
  const [copied, setCopied] = useState(false);
  const [copyFailed, setCopyFailed] = useState(false);
  const [reloadConfirmOpen, setReloadConfirmOpen] = useState(false);
  const reloadButtonRef = useRef<HTMLButtonElement | null>(null);

  async function handleCopyJson() {
    setCopyFailed(false);
    try {
      await navigator.clipboard.writeText(conflict.unsavedPayloadJson);
      setCopied(true);
      onAnnounce("Đã sao chép toàn bộ bản đang sửa dạng JSON vào bộ nhớ tạm.");
      setTimeout(() => setCopied(false), 3000);
    } catch {
      setCopyFailed(true);
      onAnnounce(
        "Trình duyệt chặn tự động sao chép; hãy mở vùng JSON bên dưới để sao chép thủ công.",
      );
    }
  }

  return (
    <section
      role="alert"
      aria-labelledby="recipe-conflict-title"
      className="space-y-4 rounded-[var(--radius-panel)] border-2 border-danger/50 bg-danger-tint/70 p-5 text-danger-ink shadow-soft"
    >
      <div className="flex items-start gap-3">
        <span
          className="mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-surface text-danger"
          aria-hidden="true"
        >
          <AlertTriangle className="h-5 w-5" />
        </span>

        <div className="min-w-0 flex-1 space-y-2">
          <h2
            id="recipe-conflict-title"
            className="font-serif text-lg font-semibold text-text-primary"
          >
            Xung đột phiên bản dữ liệu (409 RECIPE_VERSION_CONFLICT)
          </h2>

          <p className="text-sm leading-relaxed text-text-primary">
            {conflict.serverMessage}
          </p>

          <p className="text-xs leading-relaxed text-danger-ink">
            Biểu mẫu vẫn giữ nguyên toàn bộ nội dung bạn đã nhập ở phiên bản{" "}
            <span className="font-mono font-semibold">
              v{conflict.attemptedVersion}
            </span>
            . Dữ liệu không tự động ghi đè lên bản mới hơn trên máy chủ. Hãy
            sao chép bản nháp JSON bên dưới trước khi tải lại phiên bản mới
            nhất.
          </p>

          <div className="flex flex-wrap items-center gap-2.5 pt-1">
            <Button
              type="button"
              variant="outline"
              size="md"
              className="min-h-11 bg-surface"
              leftIcon={
                copied ? (
                  <Check className="h-4 w-4 text-sage-ink" />
                ) : (
                  <Copy className="h-4 w-4" />
                )
              }
              onClick={() => {
                void handleCopyJson();
              }}
            >
              {copied ? "Đã sao chép JSON" : "Sao chép bản đang sửa (JSON)"}
            </Button>

            <Button
              ref={reloadButtonRef}
              type="button"
              variant="danger"
              size="md"
              className="min-h-11"
              disabled={isReloading}
              leftIcon={<RefreshCw className="h-4 w-4" />}
              onClick={() => setReloadConfirmOpen(true)}
            >
              Tải bản mới từ máy chủ (bỏ thay đổi)
            </Button>
          </div>

          {copyFailed && (
            <p className="text-xs font-medium text-danger-ink">
              Không thể truy cập clipboard tự động. Vui lòng mở &quot;Xem JSON
              bản đang sửa&quot; bên dưới để chọn và sao chép thủ công.
            </p>
          )}

          <details className="rounded-[var(--radius-control)] border border-border bg-surface p-3 text-text-primary">
            <summary className="cursor-pointer select-none text-xs font-semibold">
              Xem &amp; sao chép thủ công JSON bản đang sửa
            </summary>
            <pre className="mt-2.5 max-h-64 overflow-auto rounded-[var(--radius-control)] bg-surface-tint p-3 font-mono text-xs leading-relaxed text-text-primary">
              {conflict.unsavedPayloadJson}
            </pre>
          </details>
        </div>
      </div>

      <ConfirmDialog
        isOpen={reloadConfirmOpen}
        title="Bỏ các thay đổi chưa lưu và tải bản mới?"
        description="Hành động này sẽ xóa toàn bộ thay đổi hiện tại trong biểu mẫu và nạp lại dữ liệu mới nhất từ máy chủ. Bạn nên sao chép JSON trước khi tiếp tục."
        confirmLabel="Xác nhận bỏ thay đổi và tải lại"
        cancelLabel="Giữ nguyên bản đang sửa"
        tone="danger"
        isConfirming={isReloading}
        returnFocusRef={reloadButtonRef}
        onCancel={() => {
          if (!isReloading) {
            setReloadConfirmOpen(false);
          }
        }}
        onConfirm={() => {
          void (async () => {
            await onConfirmReloadLatest();
            setReloadConfirmOpen(false);
          })();
        }}
      />
    </section>
  );
}
