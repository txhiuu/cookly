"use client";

import { Flag } from "lucide-react";
import { useRef, useState } from "react";
import { useOptionalAuth } from "@/components/providers/AuthProvider";
import { Button, type ButtonSize, type ButtonVariant } from "@/components/ui/button";
import type { ReportTargetType } from "@/features/moderation/types";
import { ReportModal } from "./ReportModal";

export interface ReportTargetButtonProps {
  targetType: ReportTargetType;
  targetId: string;
  targetLabel: string;
  targetOwnerId?: string | null;
  label?: string;
  ownContentLabel?: string;
  variant?: ButtonVariant;
  size?: ButtonSize;
  className?: string;
}

export function ReportTargetButton({
  targetType,
  targetId,
  targetLabel,
  targetOwnerId = null,
  label = "Báo cáo",
  ownContentLabel = "Của bạn",
  variant = "outline",
  size = "sm",
  className,
}: ReportTargetButtonProps) {
  const auth = useOptionalAuth();
  const [isModalOpen, setIsModalOpen] = useState(false);
  const triggerRef = useRef<HTMLButtonElement | null>(null);

  const isOwnContent = Boolean(
    auth?.isAuthenticated &&
      auth.user?.id &&
      targetOwnerId &&
      auth.user.id === targetOwnerId,
  );

  if (isOwnContent) {
    return (
      <Button
        type="button"
        variant="ghost"
        size={size}
        disabled
        aria-disabled="true"
        title="Bạn không thể tự báo cáo nội dung của chính mình"
        className={className}
      >
        {ownContentLabel}
      </Button>
    );
  }

  return (
    <>
      <Button
        ref={triggerRef}
        type="button"
        variant={variant}
        size={size}
        leftIcon={<Flag className="h-3.5 w-3.5" aria-hidden="true" />}
        onClick={() => setIsModalOpen(true)}
        className={className}
      >
        {label}
      </Button>

      {isModalOpen && (
        <ReportModal
          isOpen={isModalOpen}
          targetType={targetType}
          targetId={targetId}
          targetLabel={targetLabel}
          returnFocusRef={triggerRef}
          onClose={() => setIsModalOpen(false)}
        />
      )}
    </>
  );
}
