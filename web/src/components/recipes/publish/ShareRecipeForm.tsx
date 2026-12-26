"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useQuery } from "@tanstack/react-query";
import {
  ArrowRight,
  BookOpen,
  CheckCircle2,
  ChefHat,
  Clock,
  LogIn,
  RotateCcw,
  Save,
  Send,
  Trash2,
  UserPlus,
} from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useForm, type Resolver } from "react-hook-form";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge, StatusBadge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { Heading, Text } from "@/components/ui/typography";
import { fetchPublicCategories } from "@/features/categories/public-categories-api";
import {
  discardStagedRecipeImage,
  uploadRecipeImageToStaging,
  type MediaUploadResponse,
} from "@/features/media/media-api";
import {
  createRecipeDraft,
  isAmbiguousCreateOutcomeError,
  mapRecipePublishApiError,
  submitRecipeForReview,
  type CreateOutcomeState,
  type MappedRecipePublishError,
} from "@/features/recipes/recipe-publish-api";
import {
  buildCreateRecipeRequestPayload,
  createRecipePublishSchema,
  type PublishIntent,
  type RecipePublishFormValues,
} from "@/features/recipes/recipe-publish-schemas";
import type { RecipeDetailResponse } from "@/features/recipes/types";
import { registerActivePopStateGuard } from "@/lib/history-navigation-guard";
import { queryKeys } from "@/lib/query-keys";
import {
  CookingStepListEditor,
  createEmptyCookingStepRow,
} from "./CookingStepListEditor";
import {
  createEmptyIngredientRow,
  IngredientListEditor,
} from "./IngredientListEditor";
import { RecipeMediaSection } from "./RecipeMediaSection";
import { TagsAndNutritionSection } from "./TagsAndNutritionSection";

type PendingLeaveTarget =
  | { kind: "LINK"; href: string }
  | { kind: "HISTORY"; delta: number };

interface BrowserNavigationEntryLike {
  index?: number;
}

interface BrowserNavigationEventLike {
  navigationType?: string;
  cancelable?: boolean;
  destination?: BrowserNavigationEntryLike | null;
  preventDefault: () => void;
}

interface BrowserNavigationLike {
  currentEntry?: BrowserNavigationEntryLike | null;
  addEventListener?: (
    type: "navigate",
    listener: (event: BrowserNavigationEventLike) => void,
  ) => void;
  removeEventListener?: (
    type: "navigate",
    listener: (event: BrowserNavigationEventLike) => void,
  ) => void;
}

function getBrowserNavigation(): BrowserNavigationLike | null {
  if (typeof window === "undefined") {
    return null;
  }
  return (
    (window as unknown as { navigation?: BrowserNavigationLike }).navigation ??
    null
  );
}

function getBrowserHistoryIndex(): number | null {
  const idx = getBrowserNavigation()?.currentEntry?.index;
  return typeof idx === "number" && Number.isFinite(idx) ? idx : null;
}

function buildDefaultFormValues(): RecipePublishFormValues {
  return {
    title: "",
    summary: "",
    description: "",
    categoryId: "",
    difficulty: "EASY",
    servings: "2",
    prepTimeMinutes: "15",
    cookTimeMinutes: "25",
    ingredients: [createEmptyIngredientRow("ing-initial-1")],
    cookingSteps: [createEmptyCookingStepRow("step-initial-1")],
    coverImage: null,
    galleryImages: [],
    tags: [],
    nutrition: {
      calories: "",
      proteinG: "",
      carbsG: "",
      fatG: "",
      fiberG: "",
      sugarG: "",
      sodiumMg: "",
      servingUnit: "",
    },
  };
}

export function ShareRecipeSkeleton() {
  return (
    <section
      aria-busy="true"
      aria-label="Đang tải trình soạn công thức"
      className="py-10 sm:py-12"
    >
      <Container>
        <div className="mx-auto max-w-4xl space-y-6">
          <Skeleton className="h-10 w-64" />
          <Skeleton className="h-5 w-96" />
          <Card variant="elevated">
            <CardContent className="space-y-4 p-6 sm:p-8">
              <Skeleton className="h-11 w-full" />
              <div className="grid gap-4 sm:grid-cols-2">
                <Skeleton className="h-11 w-full" />
                <Skeleton className="h-11 w-full" />
              </div>
              <Skeleton className="h-32 w-full" />
            </CardContent>
          </Card>
        </div>
      </Container>
    </section>
  );
}

export function ShareRecipeForm() {
  const router = useRouter();
  const { user, isAuthenticated, isHydrating } = useAuth();

  const [submitIntent, setSubmitIntent] = useState<PublishIntent>("DRAFT");
  const intentRef = useRef<PublishIntent>("DRAFT");
  const submittingRef = useRef(false);
  const ownedStagedIdsRef = useRef<Set<string>>(new Set());

  const [activeUploadCount, setActiveUploadCount] = useState(0);
  const [stagedCount, setStagedCount] = useState(0);
  const [cleanupNotice, setCleanupNotice] = useState<string | null>(null);
  const [serverError, setServerError] = useState<MappedRecipePublishError | null>(
    null,
  );
  const [createdDraft, setCreatedDraft] = useState<RecipeDetailResponse | null>(
    null,
  );
  const [createOutcome, setCreateOutcome] = useState<CreateOutcomeState>("IDLE");
  const createOutcomeRef = useRef<CreateOutcomeState>("IDLE");
  const [pendingLeave, setPendingLeave] = useState<PendingLeaveTarget | null>(
    null,
  );
  const bypassNavigationGuardRef = useRef(false);
  const leaveBannerRef = useRef<HTMLDivElement | null>(null);
  const guardCounterRef = useRef(0);
  const [submittedRecipe, setSubmittedRecipe] =
    useState<RecipeDetailResponse | null>(null);
  const [submittingAction, setSubmittingAction] =
    useState<PublishIntent | null>(null);

  const categoriesQuery = useQuery({
    queryKey: queryKeys.catalog.categories({ page: 0, size: 100 }),
    queryFn: () =>
      fetchPublicCategories({ page: 0, size: 100, sort: "sortOrder,asc" }),
    enabled: Boolean(isAuthenticated && !isHydrating),
    staleTime: 60_000,
    retry: false,
  });

  const dynamicResolver: Resolver<RecipePublishFormValues> = (
    values,
    context,
    options,
  ) => {
    const schema = createRecipePublishSchema(intentRef.current);
    return zodResolver(schema)(values, context, options);
  };

  const {
    register,
    control,
    handleSubmit,
    setValue,
    setError,
    clearErrors,
    reset,
    formState: { errors, isSubmitting },
  } = useForm<RecipePublishFormValues>({
    resolver: dynamicResolver,
    defaultValues: buildDefaultFormValues(),
  });

  const isUnknownCreateOutcome = createOutcome === "UNKNOWN_CREATE_OUTCOME";

  useEffect(() => {
    if (!isHydrating && !isAuthenticated) {
      router.replace("/login?redirect=%2Frecipes%2Fnew");
    }
  }, [isAuthenticated, isHydrating, router]);

  useEffect(() => {
    if (!isUnknownCreateOutcome && submittingAction === null) {
      return;
    }
    const handleBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", handleBeforeUnload);
    return () => {
      window.removeEventListener("beforeunload", handleBeforeUnload);
    };
  }, [isUnknownCreateOutcome, submittingAction]);

  useEffect(() => {
    if (!isUnknownCreateOutcome) {
      return;
    }
    const handleDocumentLinkClick = (event: MouseEvent) => {
      if (
        bypassNavigationGuardRef.current ||
        event.defaultPrevented ||
        event.button !== 0 ||
        event.metaKey ||
        event.ctrlKey ||
        event.shiftKey ||
        event.altKey
      ) {
        return;
      }
      const target = event.target;
      if (!(target instanceof Element)) {
        return;
      }
      const anchor = target.closest("a[href]");
      if (!anchor) {
        return;
      }
      const rawHref = anchor.getAttribute("href");
      const linkTarget = anchor.getAttribute("target");
      if (
        !rawHref ||
        rawHref.startsWith("#") ||
        (linkTarget && linkTarget !== "_self")
      ) {
        return;
      }
      if (rawHref.startsWith("/")) {
        event.preventDefault();
        event.stopPropagation();
        setPendingLeave({ kind: "LINK", href: rawHref });
        return;
      }
      if (rawHref.startsWith(window.location.origin)) {
        event.preventDefault();
        event.stopPropagation();
        try {
          const parsed = new URL(rawHref);
          setPendingLeave({
            kind: "LINK",
            href: `${parsed.pathname}${parsed.search}${parsed.hash}`,
          });
        } catch {
          setPendingLeave({ kind: "LINK", href: rawHref });
        }
      }
    };
    document.addEventListener("click", handleDocumentLinkClick, true);
    return () => {
      document.removeEventListener("click", handleDocumentLinkClick, true);
    };
  }, [isUnknownCreateOutcome]);

  useEffect(() => {
    if (!isUnknownCreateOutcome) {
      return;
    }
    bypassNavigationGuardRef.current = false;

    guardCounterRef.current += 1;
    const guardToken = `cookly-unknown-guard-${guardCounterRef.current}`;
    const guardedHistoryIndex = getBrowserHistoryIndex();
    let isRestoring = false;
    let restoreBurstCount = 0;
    let burstResetTimer: number | null = null;

    // Stamp current history entry without pushing a duplicate history entry or altering Next.js __NA metadata.
    const existingState =
      window.history.state && typeof window.history.state === "object"
        ? (window.history.state as Record<string, unknown>)
        : {};
    try {
      window.history.replaceState(
        { ...existingState, __cooklyGuardToken: guardToken },
        "",
      );
    } catch {
      // Ignore restricted history state writes; capture guard continues safely.
    }

    const handlePopStateCapture = (event: PopStateEvent) => {
      if (bypassNavigationGuardRef.current) {
        return;
      }

      const currentIndex = getBrowserHistoryIndex();
      const stateRecord =
        event.state && typeof event.state === "object"
          ? (event.state as Record<string, unknown>)
          : null;
      const isBackOnGuardedEntry =
        stateRecord?.__cooklyGuardToken === guardToken ||
        (currentIndex !== null &&
          guardedHistoryIndex !== null &&
          currentIndex === guardedHistoryIndex);

      if (isBackOnGuardedEntry) {
        event.stopImmediatePropagation();
        isRestoring = false;
        restoreBurstCount = 0;
        return;
      }

      // Compute exact signed traversal delta (Back < 0, Forward > 0) when Navigation API exists.
      let traversalDelta = -1;
      if (currentIndex !== null && guardedHistoryIndex !== null) {
        traversalDelta = currentIndex - guardedHistoryIndex;
      }

      if (traversalDelta === 0) {
        event.stopImmediatePropagation();
        isRestoring = false;
        return;
      }

      // Prevent Next.js AppRouter bubble listener from running ACTION_RESTORE and unmounting form state.
      event.stopImmediatePropagation();
      setPendingLeave({ kind: "HISTORY", delta: traversalDelta });

      if (restoreBurstCount >= 6) {
        isRestoring = false;
        return;
      }

      if (!isRestoring || traversalDelta !== 0) {
        isRestoring = true;
        restoreBurstCount += 1;
        if (burstResetTimer !== null) {
          window.clearTimeout(burstResetTimer);
        }
        burstResetTimer = window.setTimeout(() => {
          restoreBurstCount = 0;
          isRestoring = false;
        }, 300);
        window.history.go(-traversalDelta);
      }
    };

    const navApi = getBrowserNavigation();
    const handleNavigateCancelable = (event: BrowserNavigationEventLike) => {
      if (bypassNavigationGuardRef.current) {
        return;
      }
      if (event.navigationType !== "traverse" || !event.cancelable) {
        return;
      }
      const fromIndex = getBrowserHistoryIndex();
      const destIndex = event.destination?.index;
      if (
        guardedHistoryIndex !== null &&
        typeof destIndex === "number" &&
        Number.isFinite(destIndex) &&
        destIndex === guardedHistoryIndex
      ) {
        return;
      }
      let delta = -1;
      if (
        fromIndex !== null &&
        typeof destIndex === "number" &&
        Number.isFinite(destIndex)
      ) {
        delta = destIndex - fromIndex;
      }
      if (delta === 0) {
        return;
      }
      // Cancel same-document Back/Forward BEFORE browser history cursor moves or popstate fires.
      event.preventDefault();
      setPendingLeave({ kind: "HISTORY", delta });
    };

    navApi?.addEventListener?.("navigate", handleNavigateCancelable);
    const unregisterPopStateGuard = registerActivePopStateGuard(
      handlePopStateCapture,
    );
    return () => {
      if (burstResetTimer !== null) {
        window.clearTimeout(burstResetTimer);
      }
      navApi?.removeEventListener?.("navigate", handleNavigateCancelable);
      unregisterPopStateGuard();
    };
  }, [isUnknownCreateOutcome]);

  useEffect(() => {
    if (!pendingLeave) {
      return;
    }
    leaveBannerRef.current?.scrollIntoView?.({
      behavior: "smooth",
      block: "center",
    });
    leaveBannerRef.current?.focus?.({ preventScroll: true });
  }, [pendingLeave]);

  if (isHydrating) {
    return <ShareRecipeSkeleton />;
  }

  if (!isAuthenticated || !user) {
    return (
      <section className="py-10 sm:py-14">
        <Container size="narrow">
          <Card variant="elevated">
            <CardContent className="space-y-5 p-6 sm:p-8">
              <Badge variant="outline">Yêu cầu đăng nhập</Badge>
              <div className="space-y-2">
                <Heading variant="h1" as="h1">
                  Chia sẻ công thức của bạn
                </Heading>
                <Text variant="body" muted>
                  Bạn cần đăng nhập tài khoản Cookly để tạo bản nháp, tải ảnh
                  món ăn lên Cloudinary và gửi công thức vào hàng chờ kiểm duyệt.
                </Text>
              </div>
              <div className="flex flex-wrap items-center gap-3">
                <Link
                  href="/login?redirect=%2Frecipes%2Fnew"
                  className={buttonVariants({ variant: "primary", size: "md" })}
                >
                  <LogIn className="h-4 w-4" aria-hidden="true" />
                  Đăng nhập
                </Link>
                <Link
                  href="/register?redirect=%2Frecipes%2Fnew"
                  className={buttonVariants({ variant: "outline", size: "md" })}
                >
                  <UserPlus className="h-4 w-4" aria-hidden="true" />
                  Đăng ký tài khoản
                </Link>
                <Link
                  href="/explore"
                  className={buttonVariants({ variant: "ghost", size: "md" })}
                >
                  Khám phá công thức
                  <ArrowRight className="h-4 w-4" aria-hidden="true" />
                </Link>
              </div>
            </CardContent>
          </Card>
        </Container>
      </section>
    );
  }

  const handleUploadFile = async (file: File): Promise<MediaUploadResponse> => {
    if (createOutcomeRef.current !== "IDLE" || createdDraft !== null) {
      throw new Error(
        "Không thể tải thêm ảnh khi trạng thái lưu công thức đang khóa hoặc chưa xác định.",
      );
    }
    setCleanupNotice(null);
    setActiveUploadCount((count) => count + 1);
    try {
      const uploaded = await uploadRecipeImageToStaging(file);
      ownedStagedIdsRef.current.add(uploaded.assetId);
      setStagedCount(ownedStagedIdsRef.current.size);
      return uploaded;
    } catch (error) {
      const mapped = mapRecipePublishApiError(error, "upload");
      throw new Error(mapped.message);
    } finally {
      setActiveUploadCount((count) => Math.max(0, count - 1));
    }
  };

  const handleDiscardStagedAsset = async (assetId: string): Promise<void> => {
    // Only discard unattached STAGED assets created by this editor session.
    // Never delete once POST /recipes may have committed (UNKNOWN_CREATE_OUTCOME) or created a draft.
    if (
      createOutcomeRef.current !== "IDLE" ||
      createdDraft !== null ||
      !ownedStagedIdsRef.current.has(assetId)
    ) {
      return;
    }
    ownedStagedIdsRef.current.delete(assetId);
    setStagedCount(ownedStagedIdsRef.current.size);
    try {
      await discardStagedRecipeImage(assetId);
    } catch (error) {
      const mapped = mapRecipePublishApiError(error, "discard");
      setCleanupNotice(
        `${mapped.message} Ảnh tạm chưa gắn công thức sẽ được hệ thống tự dọn theo chu kỳ.`,
      );
    }
  };

  const handleDiscardAllSessionStaged = async () => {
    if (createOutcomeRef.current !== "IDLE" || createdDraft !== null) {
      return;
    }
    const remainingIds = Array.from(ownedStagedIdsRef.current);
    if (remainingIds.length === 0) {
      return;
    }
    for (const id of remainingIds) {
      await handleDiscardStagedAsset(id);
    }
    setValue("coverImage", null);
    setValue("galleryImages", []);
    setCleanupNotice("Đã dọn các ảnh tạm chưa gắn từ phiên soạn thảo hiện tại.");
  };

  const executeRetrySubmitReview = async () => {
    if (!createdDraft || submittingRef.current) {
      return;
    }
    submittingRef.current = true;
    setSubmittingAction("SUBMIT_REVIEW");
    setServerError(null);
    try {
      const reviewed = await submitRecipeForReview(createdDraft.id);
      setCreatedDraft(reviewed);
      setSubmittedRecipe(reviewed);
    } catch (error) {
      setServerError(mapRecipePublishApiError(error, "submit"));
    } finally {
      submittingRef.current = false;
      setSubmittingAction(null);
    }
  };

  const onValidSubmit = async (values: RecipePublishFormValues) => {
    if (submittingRef.current || activeUploadCount > 0) {
      return;
    }

    const intent = intentRef.current;

    if (createdDraft && intent === "SUBMIT_REVIEW") {
      await executeRetrySubmitReview();
      return;
    }

    if (createOutcomeRef.current !== "IDLE" || createdDraft !== null) {
      return;
    }

    submittingRef.current = true;
    setSubmittingAction(intent);
    setServerError(null);
    setCleanupNotice(null);
    clearErrors();

    try {
      const payload = buildCreateRecipeRequestPayload(values);
      const created = await createRecipeDraft(payload);

      // Once POST /recipes commits, its referenced images transition from STAGED to ATTACHED.
      for (const img of payload.images) {
        if (values.coverImage?.publicId === img.cloudinaryPublicId) {
          ownedStagedIdsRef.current.delete(values.coverImage.assetId);
        }
        for (const g of values.galleryImages) {
          if (g.publicId === img.cloudinaryPublicId) {
            ownedStagedIdsRef.current.delete(g.assetId);
          }
        }
        for (const s of values.cookingSteps) {
          if (s.stepImage?.publicId === img.cloudinaryPublicId) {
            ownedStagedIdsRef.current.delete(s.stepImage.assetId);
          }
        }
      }
      setStagedCount(ownedStagedIdsRef.current.size);

      createOutcomeRef.current = "KNOWN_DRAFT";
      setCreateOutcome("KNOWN_DRAFT");
      setCreatedDraft(created);

      if (intent === "DRAFT") {
        setSubmittedRecipe(created);
        return;
      }

      try {
        const submitted = await submitRecipeForReview(created.id);
        setCreatedDraft(submitted);
        setSubmittedRecipe(submitted);
      } catch (submitErr) {
        // Keep createdDraft intact so retry calls ONLY /submit-review without duplicating recipe or failing STAGED claim.
        setServerError(mapRecipePublishApiError(submitErr, "submit"));
      }
    } catch (createErr) {
      const ambiguous = isAmbiguousCreateOutcomeError(createErr);
      const mapped = mapRecipePublishApiError(createErr, "create");
      if (ambiguous) {
        // Stop further POST /recipes calls and DELETE /media/images/staged/* calls cleanly.
        createOutcomeRef.current = "UNKNOWN_CREATE_OUTCOME";
        setCreateOutcome("UNKNOWN_CREATE_OUTCOME");
      }
      setServerError(mapped);

      if (!ambiguous) {
        for (const [field, msg] of Object.entries(mapped.fieldErrors)) {
          if (
            field === "title" ||
            field === "summary" ||
            field === "description" ||
            field === "categoryId" ||
            field === "difficulty" ||
            field === "servings" ||
            field === "prepTimeMinutes" ||
            field === "cookTimeMinutes"
          ) {
            setError(field, { type: "server", message: msg });
          }
        }
      }
    } finally {
      submittingRef.current = false;
      setSubmittingAction(null);
    }
  };

  const handleResetForAnotherRecipe = () => {
    setSubmittedRecipe(null);
    setCreatedDraft(null);
    createOutcomeRef.current = "IDLE";
    setCreateOutcome("IDLE");
    setPendingLeave(null);
    bypassNavigationGuardRef.current = false;
    setServerError(null);
    setCleanupNotice(null);
    ownedStagedIdsRef.current.clear();
    setStagedCount(0);
    intentRef.current = "DRAFT";
    setSubmitIntent("DRAFT");
    reset(buildDefaultFormValues());
  };

  const activeCategories = categoriesQuery.data?.items ?? [];
  const categoriesLoading = categoriesQuery.isLoading;
  const categoriesFailed =
    categoriesQuery.isError ||
    (categoriesQuery.data !== undefined && !categoriesQuery.data.ok);

  if (submittedRecipe) {
    const isPendingReview = submittedRecipe.status === "PENDING_REVIEW";
    return (
      <section className="py-10 sm:py-14">
        <Container size="narrow">
          <Card variant="elevated">
            <CardHeader className="border-b border-border">
              <div className="flex flex-wrap items-center gap-2.5">
                <StatusBadge status={submittedRecipe.status} />
                <Badge variant="outline" tabularNums>
                  Mã: {submittedRecipe.recipeCode}
                </Badge>
              </div>
              <Heading variant="h1" as="h1" className="mt-3">
                {isPendingReview
                  ? "Đã gửi công thức chờ kiểm duyệt"
                  : "Đã lưu bản nháp công thức"}
              </Heading>
              <Text variant="body" muted className="mt-2">
                {isPendingReview
                  ? "Công thức của bạn đang ở trạng thái PENDING_REVIEW và sẽ hiển thị công khai sau khi ban quản trị xét duyệt."
                  : "Công thức đã được lưu an toàn ở trạng thái DRAFT (riêng tư, chưa hiển thị công khai)."}
              </Text>
            </CardHeader>

            <CardContent className="space-y-4 pt-6">
              {serverError && (
                <FeedbackBanner
                  tone={serverError.tone}
                  title={serverError.title}
                  message={serverError.message}
                />
              )}

              <dl className="grid gap-3 rounded-[var(--radius-control)] border border-border bg-surface-tint p-4 text-sm sm:grid-cols-2">
                <div>
                  <dt className="text-xs font-semibold text-text-muted">
                    Tên món ăn
                  </dt>
                  <dd className="mt-0.5 font-semibold text-text-primary">
                    {submittedRecipe.title}
                  </dd>
                </div>
                <div>
                  <dt className="text-xs font-semibold text-text-muted">
                    Trạng thái hiện tại
                  </dt>
                  <dd className="mt-0.5 font-semibold text-text-primary">
                    {submittedRecipe.status}
                  </dd>
                </div>
                <div>
                  <dt className="text-xs font-semibold text-text-muted">
                    Định danh hệ thống (Slug)
                  </dt>
                  <dd className="mt-0.5 text-text-primary break-all">
                    {submittedRecipe.slug}
                  </dd>
                </div>
                <div>
                  <dt className="text-xs font-semibold text-text-muted">
                    Nguyên liệu / Bước nấu / Ảnh
                  </dt>
                  <dd className="mt-0.5 text-text-primary tabular-nums">
                    {submittedRecipe.ingredients.length} nguyên liệu •{" "}
                    {submittedRecipe.cookingSteps.length} bước •{" "}
                    {submittedRecipe.images.length} ảnh
                  </dd>
                </div>
              </dl>

              {submittedRecipe.status === "DRAFT" && (
                <div className="rounded-[var(--radius-control)] border border-border bg-butter-tint/45 px-4 py-3 text-sm text-text-primary">
                  <p className="font-semibold">
                    Muốn gửi bản nháp này đi kiểm duyệt?
                  </p>
                  <p className="mt-1 text-xs text-text-muted">
                    Yêu cầu bản nháp đã có ít nhất 1 nguyên liệu và 1 bước thực
                    hiện.
                  </p>
                  <div className="mt-3">
                    <Button
                      type="button"
                      variant="primary"
                      size="sm"
                      isLoading={submittingAction === "SUBMIT_REVIEW"}
                      loadingLabel="Đang gửi duyệt..."
                      leftIcon={<Send className="h-3.5 w-3.5" />}
                      onClick={() => void executeRetrySubmitReview()}
                    >
                      Gửi bản nháp để kiểm duyệt
                    </Button>
                  </div>
                </div>
              )}
            </CardContent>

            <CardFooter className="flex flex-wrap items-center justify-between gap-3">
              <Button
                type="button"
                variant="outline"
                size="md"
                leftIcon={<RotateCcw className="h-4 w-4" />}
                onClick={handleResetForAnotherRecipe}
              >
                Chia sẻ công thức khác
              </Button>
              <div className="flex flex-wrap gap-2.5">
                <Link
                  href="/profile"
                  className={buttonVariants({ variant: "ghost", size: "md" })}
                >
                  Hồ sơ cá nhân
                </Link>
                <Link
                  href="/explore"
                  className={buttonVariants({ variant: "primary", size: "md" })}
                >
                  <BookOpen className="h-4 w-4" aria-hidden="true" />
                  Khám phá công thức
                </Link>
              </div>
            </CardFooter>
          </Card>
        </Container>
      </section>
    );
  }

  const pending = isSubmitting || submittingAction !== null;
  const uploadInFlight = activeUploadCount > 0;
  const lockEditing = pending || Boolean(createdDraft) || isUnknownCreateOutcome;

  return (
    <section className="py-8 sm:py-12">
      <Container>
        <div className="mx-auto max-w-4xl space-y-6">
          {/* Editorial Header */}
          <div className="space-y-3 border-b border-border pb-6">
            <div className="flex flex-wrap items-center gap-2">
              <Badge variant="sage">
                <ChefHat className="h-3.5 w-3.5" aria-hidden="true" />
                Chia sẻ công thức Cookly
              </Badge>
              <Badge variant="outline">Tác giả: {user.fullName}</Badge>
            </div>
            <Heading variant="h1" as="h1">
              Đăng công thức món ngon mới
            </Heading>
            <Text variant="body" muted className="max-w-2xl">
              Hoàn thiện thông tin món ăn, nguyên liệu, từng bước nấu và hình ảnh
              minh họa. Bạn có thể lưu bản nháp hoặc gửi vào hàng chờ kiểm
              duyệt để được xét duyệt và xuất bản công khai.
            </Text>
          </div>

          {categoriesFailed && (
            <FeedbackBanner
              tone="warning"
              title="Chưa thể tải danh mục món ăn từ máy chủ"
              message="Backend chưa trả về danh sách danh mục hoạt động. Bạn cần chọn danh mục hợp lệ trước khi tạo công thức."
              action={
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  onClick={() => void categoriesQuery.refetch()}
                >
                  Thử lại
                </Button>
              }
            />
          )}

          {cleanupNotice && (
            <FeedbackBanner tone="info" message={cleanupNotice} />
          )}

          {createdDraft && (
            <FeedbackBanner
              tone="warning"
              title={`Đã lưu bản nháp (${createdDraft.recipeCode}) nhưng bước gửi duyệt chưa hoàn tất`}
              message="Ảnh và bản nháp của bạn đã được lưu an toàn trên máy chủ. Hãy bấm thử gửi duyệt lại mà không cần tạo lại bản nháp."
              action={
                <Button
                  type="button"
                  variant="primary"
                  size="sm"
                  isLoading={submittingAction === "SUBMIT_REVIEW"}
                  loadingLabel="Đang gửi lại..."
                  onClick={() => void executeRetrySubmitReview()}
                >
                  Thử gửi kiểm duyệt lại
                </Button>
              }
            />
          )}

          {isUnknownCreateOutcome && (
            <div className="space-y-3">
              <FeedbackBanner
                tone="warning"
                title={
                  serverError?.title ??
                  "Không thể xác định công thức đã được lưu hay chưa"
                }
                message={
                  serverError?.message ??
                  "Không nhận được phản hồi xác nhận từ chối rõ ràng sau khi gửi yêu cầu tạo công thức. Backend có thể đã lưu bản nháp và gắn các ảnh tải lên; chức năng tự động đối soát/Idempotency-Key hoặc tra cứu bản nháp cá nhân hiện chưa được hỗ trợ. Hệ thống đã khóa tạo mới và khóa xóa ảnh tạm, đồng thời giữ nguyên dữ liệu bạn đã nhập trong bộ nhớ trang hiện tại (sẽ mất nếu tải lại, đóng tab hoặc rời trang)."
                }
                action={
                  <div className="flex flex-wrap gap-2">
                    <Link
                      href="/profile"
                      className={buttonVariants({ variant: "outline", size: "sm" })}
                    >
                      Hồ sơ cá nhân
                    </Link>
                    <Link
                      href="/explore"
                      className={buttonVariants({ variant: "ghost", size: "sm" })}
                    >
                      Khám phá công thức
                    </Link>
                  </div>
                }
              />

              {pendingLeave && (
                <div
                  ref={leaveBannerRef}
                  tabIndex={-1}
                  className="outline-none"
                >
                  <FeedbackBanner
                    tone="error"
                    title="Xác nhận rời khỏi trang soạn công thức"
                    message={
                      pendingLeave.kind === "HISTORY"
                        ? "Bạn vừa bấm điều hướng lịch sử trình duyệt (Quay lại / Đi tiếp). Dữ liệu công thức và trạng thái khóa an toàn chỉ được lưu trong bộ nhớ trang hiện tại, không tự khôi phục nếu rời trang hoặc tải lại. Hãy chọn ở lại giữ dữ liệu hoặc xác nhận rời khỏi trang."
                        : `Dữ liệu công thức và trạng thái khóa an toàn chỉ được lưu trong bộ nhớ trang hiện tại, không tự khôi phục sau khi chuyển sang "${pendingLeave.href}" hoặc tải lại trang. Nếu rời khỏi trang ngay, bạn sẽ mất dữ liệu đang hiển thị và hiện chưa có cơ chế tự đối soát bản nháp trên máy chủ.`
                    }
                    action={
                      <div className="flex flex-wrap gap-2">
                        <Button
                          type="button"
                          variant="outline"
                          size="sm"
                          onClick={() => setPendingLeave(null)}
                        >
                          Ở lại giữ dữ liệu
                        </Button>
                        <Button
                          type="button"
                          variant="danger"
                          size="sm"
                          onClick={() => {
                            const target = pendingLeave;
                            bypassNavigationGuardRef.current = true;
                            setPendingLeave(null);
                            if (target.kind === "HISTORY") {
                              window.history.go(target.delta);
                            } else {
                              router.push(target.href);
                            }
                          }}
                        >
                          Rời khỏi trang
                        </Button>
                      </div>
                    }
                  />
                </div>
              )}
            </div>
          )}

          {serverError && !createdDraft && !isUnknownCreateOutcome && (
            <FeedbackBanner
              tone={serverError.tone}
              title={serverError.title}
              message={serverError.message}
              action={
                serverError.requiresReauth ? (
                  <Link
                    href="/login?redirect=%2Frecipes%2Fnew"
                    className={buttonVariants({ variant: "outline", size: "sm" })}
                  >
                    Đăng nhập lại
                  </Link>
                ) : undefined
              }
            />
          )}

          <form
            noValidate
            onSubmit={(event) => {
              void handleSubmit(onValidSubmit)(event);
            }}
            className="space-y-8"
          >
            {/* Section 1: Basic Info & Timing */}
            <Card variant="elevated">
              <CardContent className="space-y-5 p-5 sm:p-7">
                <div className="border-b border-border pb-3">
                  <h2 className="typo-h2 text-text-primary">
                    Thông tin cơ bản &amp; Thời gian
                  </h2>
                  <p className="mt-1 text-sm text-text-muted">
                    Các thông tin giúp người nấu hiểu nhanh món ăn, khẩu phần và
                    thời lượng thực hiện.
                  </p>
                </div>

                <FormField
                  label="Tên món ăn"
                  htmlFor="recipe-title"
                  required
                  error={errors.title?.message}
                >
                  <Input
                    id="recipe-title"
                    type="text"
                    placeholder="VD: Phở bò Hà Nội truyền thống"
                    disabled={lockEditing}
                    invalid={Boolean(errors.title)}
                    aria-describedby={
                      errors.title ? "recipe-title-error" : undefined
                    }
                    {...register("title")}
                  />
                </FormField>

                <div className="grid gap-4 sm:grid-cols-2">
                  <FormField
                    label="Danh mục món ăn"
                    htmlFor="recipe-category"
                    required
                    error={errors.categoryId?.message}
                  >
                    <Select
                      id="recipe-category"
                      disabled={lockEditing || categoriesLoading}
                      invalid={Boolean(errors.categoryId)}
                      placeholder={
                        categoriesLoading
                          ? "Đang tải danh mục..."
                          : activeCategories.length === 0
                            ? "Chưa có danh mục khả dụng"
                            : "Chọn danh mục món ăn"
                      }
                      options={activeCategories.map((cat) => ({
                        label: cat.name,
                        value: cat.id,
                      }))}
                      {...register("categoryId")}
                    />
                  </FormField>

                  <FormField
                    label="Độ khó"
                    htmlFor="recipe-difficulty"
                    required
                    error={errors.difficulty?.message}
                  >
                    <Select
                      id="recipe-difficulty"
                      disabled={lockEditing}
                      invalid={Boolean(errors.difficulty)}
                      options={[
                        { label: "Dễ (EASY)", value: "EASY" },
                        { label: "Trung bình (MEDIUM)", value: "MEDIUM" },
                        { label: "Nâng cao (HARD)", value: "HARD" },
                      ]}
                      {...register("difficulty")}
                    />
                  </FormField>
                </div>

                <div className="grid gap-4 sm:grid-cols-3">
                  <FormField
                    label="Khẩu phần (người)"
                    htmlFor="recipe-servings"
                    required
                    error={errors.servings?.message}
                  >
                    <Input
                      id="recipe-servings"
                      type="text"
                      inputMode="numeric"
                      disabled={lockEditing}
                      invalid={Boolean(errors.servings)}
                      {...register("servings")}
                    />
                  </FormField>

                  <FormField
                    label="Thời gian chuẩn bị (phút)"
                    htmlFor="recipe-prep-time"
                    required
                    error={errors.prepTimeMinutes?.message}
                  >
                    <Input
                      id="recipe-prep-time"
                      type="text"
                      inputMode="numeric"
                      leftIcon={<Clock className="h-4 w-4" />}
                      disabled={lockEditing}
                      invalid={Boolean(errors.prepTimeMinutes)}
                      {...register("prepTimeMinutes")}
                    />
                  </FormField>

                  <FormField
                    label="Thời gian nấu (phút)"
                    htmlFor="recipe-cook-time"
                    required
                    error={errors.cookTimeMinutes?.message}
                  >
                    <Input
                      id="recipe-cook-time"
                      type="text"
                      inputMode="numeric"
                      leftIcon={<Clock className="h-4 w-4" />}
                      disabled={lockEditing}
                      invalid={Boolean(errors.cookTimeMinutes)}
                      {...register("cookTimeMinutes")}
                    />
                  </FormField>
                </div>

                <FormField
                  label="Tóm tắt ngắn (tùy chọn)"
                  htmlFor="recipe-summary"
                  hint="Tối đa 500 ký tự — hiển thị trên thẻ xem trước công thức."
                  error={errors.summary?.message}
                >
                  <Textarea
                    id="recipe-summary"
                    rows={2}
                    placeholder="Điểm đặc sắc nhất của món ăn trong 1–2 câu ngắn..."
                    disabled={lockEditing}
                    invalid={Boolean(errors.summary)}
                    {...register("summary")}
                  />
                </FormField>

                <FormField
                  label="Câu chuyện & mô tả chi tiết (tùy chọn)"
                  htmlFor="recipe-description"
                  error={errors.description?.message}
                >
                  <Textarea
                    id="recipe-description"
                    rows={4}
                    placeholder="Ghi chú hương vị, nguồn cảm hứng hoặc lưu ý chọn nguyên liệu..."
                    disabled={lockEditing}
                    invalid={Boolean(errors.description)}
                    {...register("description")}
                  />
                </FormField>
              </CardContent>
            </Card>

            {/* Section 2: Ingredients */}
            <Card variant="elevated">
              <CardContent className="p-5 sm:p-7">
                <IngredientListEditor
                  control={control}
                  register={register}
                  setValue={setValue}
                  errors={errors}
                  disabled={lockEditing}
                />
              </CardContent>
            </Card>

            {/* Section 3: Cooking Steps */}
            <Card variant="elevated">
              <CardContent className="p-5 sm:p-7">
                <CookingStepListEditor
                  control={control}
                  register={register}
                  setValue={setValue}
                  errors={errors}
                  disabled={lockEditing}
                  onUploadFile={handleUploadFile}
                  onDiscardStagedAsset={handleDiscardStagedAsset}
                />
              </CardContent>
            </Card>

            {/* Section 4: Images */}
            <Card variant="elevated">
              <CardContent className="p-5 sm:p-7">
                <RecipeMediaSection
                  control={control}
                  register={register}
                  setValue={setValue}
                  errors={errors}
                  disabled={lockEditing}
                  onUploadFile={handleUploadFile}
                  onDiscardStagedAsset={handleDiscardStagedAsset}
                />
              </CardContent>
            </Card>

            {/* Section 5: Tags & Optional Nutrition */}
            <TagsAndNutritionSection
              control={control}
              register={register}
              setValue={setValue}
              errors={errors}
              disabled={lockEditing}
            />

            {/* Sticky / Clear Submission Footer */}
            <Card variant="tint" className="scroll-mt-24">
              <CardContent className="flex flex-col gap-4 p-5 lg:flex-row lg:items-center lg:justify-between lg:p-6">
                <div className="space-y-1">
                  <p className="flex items-center gap-1.5 text-sm font-semibold text-text-primary">
                    <CheckCircle2
                      className="h-4 w-4 text-sage-ink"
                      aria-hidden="true"
                    />
                    Quy trình xuất bản công thức
                  </p>
                  <p className="text-xs leading-relaxed text-text-muted">
                    “Lưu bản nháp” lưu công thức ở chế độ riêng tư. “Gửi kiểm
                    duyệt” chuyển công thức sang hàng chờ duyệt trước khi hiển
                    thị công khai.
                  </p>
                  {uploadInFlight && (
                    <p
                      role="status"
                      className="text-xs font-medium text-terracotta-ink"
                    >
                      Đang tải {activeUploadCount} ảnh lên máy chủ — vui lòng đợi
                      tải xong trước khi lưu.
                    </p>
                  )}
                  {isUnknownCreateOutcome && (
                    <p
                      role="status"
                      className="text-xs font-medium text-terracotta-ink"
                    >
                      Đã khóa tạo mới và xóa ảnh tạm vì kết quả phản hồi tạo công
                      thức chưa xác định. Toàn bộ dữ liệu đã nhập vẫn được giữ
                      nguyên bên trên.
                    </p>
                  )}
                </div>

                <div className="flex shrink-0 flex-wrap items-center gap-2.5 lg:justify-end">
                  {stagedCount > 0 && !createdDraft && (
                    <Button
                      type="button"
                      variant="ghost"
                      size="sm"
                      disabled={lockEditing || uploadInFlight || isUnknownCreateOutcome}
                      leftIcon={<Trash2 className="h-3.5 w-3.5" />}
                      onClick={() => void handleDiscardAllSessionStaged()}
                    >
                      Dọn ảnh tạm
                    </Button>
                  )}

                  <Button
                    type="submit"
                    variant="outline"
                    size="md"
                    disabled={lockEditing || uploadInFlight || isUnknownCreateOutcome}
                    isLoading={pending && submitIntent === "DRAFT"}
                    loadingLabel="Đang lưu bản nháp..."
                    leftIcon={<Save className="h-4 w-4" />}
                    onClick={() => {
                      intentRef.current = "DRAFT";
                      setSubmitIntent("DRAFT");
                    }}
                  >
                    Lưu bản nháp
                  </Button>

                  <Button
                    type="submit"
                    variant="primary"
                    size="md"
                    disabled={
                      Boolean(createdDraft) ||
                      uploadInFlight ||
                      pending ||
                      isUnknownCreateOutcome
                    }
                    isLoading={pending && submitIntent === "SUBMIT_REVIEW"}
                    loadingLabel="Đang gửi duyệt..."
                    leftIcon={<Send className="h-4 w-4" />}
                    onClick={() => {
                      intentRef.current = "SUBMIT_REVIEW";
                      setSubmitIntent("SUBMIT_REVIEW");
                    }}
                  >
                    Gửi kiểm duyệt
                  </Button>
                </div>
              </CardContent>
            </Card>
          </form>
        </div>
      </Container>
    </section>
  );
}
