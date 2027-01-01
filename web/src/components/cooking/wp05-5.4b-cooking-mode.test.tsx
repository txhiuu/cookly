import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { CookingModeView } from "@/components/cooking/CookingModeView";
import { ToastProvider } from "@/components/ui/toast";
import {
  addTimeToTimer,
  createCookingTimer,
  formatCountdownClock,
  getRemainingMsAt,
  pauseTimer,
  resetTimer,
  startOrResumeTimer,
  syncCookingTimers,
} from "@/features/cooking/cooking-timer-engine";
import type { CookingModeResponse } from "@/features/recipes/types";

const mockFetchPublicApiJson = vi.fn();
const mockNotFound = vi.fn(() => {
  throw new Error("NEXT_NOT_FOUND");
});

vi.mock("next/navigation", async (importOriginal) => {
  const actual = await importOriginal<typeof import("next/navigation")>();
  return {
    ...actual,
    notFound: () => mockNotFound(),
    useRouter: () => ({ push: vi.fn(), replace: vi.fn() }),
  };
});

vi.mock("@/lib/public-fetch", () => ({
  fetchPublicApiJson: (...args: unknown[]) => mockFetchPublicApiJson(...args),
}));

import RecipeCookingModePage from "@/app/recipes/[slug]/cooking/page";
import { fetchCookingModeBySlugOrId } from "@/features/recipes/public-recipes-api";

function makeCookingModeSample(): CookingModeResponse {
  return {
    recipeId: "11111111-1111-4111-8111-111111111111",
    recipeCode: "PHO-001",
    title: "Phở bò Hà Nội nước trong truyền thống",
    slug: "pho-bo-ha-noi",
    prepTimeMinutes: 30,
    cookTimeMinutes: 120,
    totalTimeMinutes: 150,
    servings: 4,
    coverImageUrl: null,
    ingredients: [
      {
        id: "ing-1",
        ingredientId: "m-1",
        ingredientName: "Xương ống bò",
        groupName: "Nước dùng",
        quantity: 1000,
        unit: "g",
        preparationNote: null,
        optional: false,
        sortOrder: 0,
      },
      {
        id: "ing-2",
        ingredientId: "m-2",
        ingredientName: "Quẩy giòn ăn kèm",
        groupName: "Ăn kèm",
        quantity: null,
        unit: null,
        preparationNote: null,
        optional: true,
        sortOrder: 1,
      },
    ],
    steps: [
      {
        id: "step-1",
        stepNumber: 1,
        title: "Chần xương",
        instruction: "Chần sơ xương bò 5 phút rồi rửa sạch.",
        durationSeconds: 300,
        tip: "Chần đủ 5 phút giúp nước dùng trong.",
        images: [],
      },
      {
        id: "step-2",
        stepNumber: 2,
        title: "Ninh nước dùng",
        instruction: "Ninh lửa nhỏ và hớt bọt đều tay.",
        durationSeconds: 45,
        tip: null,
        images: [],
      },
    ],
  };
}

describe("WP05-5.4B Client-Only Cooking Mode, Timers & Screen Wake Lock", () => {
  const originalWakeLockDescriptor = Object.getOwnPropertyDescriptor(
    navigator,
    "wakeLock",
  );
  const originalVisibilityDescriptor = Object.getOwnPropertyDescriptor(
    document,
    "visibilityState",
  );
  const originalTitle = document.title;

  function setVisibilityState(value: "visible" | "hidden") {
    Object.defineProperty(document, "visibilityState", {
      configurable: true,
      get: () => value,
    });
  }

  function renderCookingMode(
    cookingMode: CookingModeResponse = makeCookingModeSample(),
    autoRequestWakeLock = true,
  ) {
    return render(
      <ToastProvider>
        <CookingModeView
          cookingMode={cookingMode}
          autoRequestWakeLock={autoRequestWakeLock}
        />
      </ToastProvider>,
    );
  }

  beforeEach(() => {
    setVisibilityState("visible");
    document.title = "Cookly Test";
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
    if (originalWakeLockDescriptor) {
      Object.defineProperty(navigator, "wakeLock", originalWakeLockDescriptor);
    } else {
      delete (navigator as unknown as { wakeLock?: unknown }).wakeLock;
    }
    if (originalVisibilityDescriptor) {
      Object.defineProperty(
        document,
        "visibilityState",
        originalVisibilityDescriptor,
      );
    }
    document.title = originalTitle;
  });

  it("validates pure targetEndEpochMs arithmetic, pause/resume/reset/+1m, and zero background drift", () => {
    const t0 = 1_700_000_000_000;
    let timer = createCookingTimer({
      id: "t-1",
      label: "Ninh nước",
      durationSeconds: 90,
      stepNumber: 1,
      autoStart: true,
      nowMs: t0,
    });

    expect(timer.targetEndEpochMs).toBe(t0 + 90_000);
    // Delayed callback by 30 seconds stays strictly aligned with targetEndEpochMs
    expect(getRemainingMsAt(timer, t0 + 30_000)).toBe(60_000);

    timer = pauseTimer(timer, t0 + 35_000);
    expect(timer.status).toBe("PAUSED");
    expect(timer.targetEndEpochMs).toBeNull();
    expect(timer.remainingMs).toBe(55_000);

    timer = addTimeToTimer(timer, 60_000, t0 + 40_000);
    expect(timer.remainingMs).toBe(115_000);

    timer = startOrResumeTimer(timer, t0 + 40_000);
    expect(timer.status).toBe("RUNNING");
    expect(timer.targetEndEpochMs).toBe(t0 + 40_000 + 115_000);

    const completedSync = syncCookingTimers([timer], t0 + 40_000 + 120_000);
    expect(completedSync.newlyCompleted).toHaveLength(1);
    expect(completedSync.timers[0].status).toBe("DONE");
    expect(completedSync.timers[0].completedAnnounced).toBe(true);
    expect(formatCountdownClock(completedSync.timers[0].remainingMs)).toBe("00:00");

    // Repeated sync does NOT re-trigger completion
    const secondSync = syncCookingTimers(completedSync.timers, t0 + 40_000 + 125_000);
    expect(secondSync.newlyCompleted).toHaveLength(0);

    const reset = resetTimer(completedSync.timers[0]);
    expect(reset.status).toBe("IDLE");
    expect(reset.remainingMs).toBe(90_000);
    expect(reset.completedAnnounced).toBe(false);
  });

  it("runs multiple concurrent timers, recovers across visibility jumps without drift, notifies once, and cleans up listeners", async () => {
    vi.useFakeTimers();
    let fakeNow = 1_800_000_000_000;
    vi.spyOn(Date, "now").mockImplementation(() => fakeNow);

    const clearIntervalSpy = vi.spyOn(globalThis, "clearInterval");
    const docRemoveSpy = vi.spyOn(document, "removeEventListener");
    const winRemoveSpy = vi.spyOn(window, "removeEventListener");

    const { unmount } = renderCookingMode();

    // Start Step 1 timer (300s = 05:00, auto-starts)
    fireEvent.click(
      screen.getByRole("button", { name: /\+ Đặt hẹn giờ bước 1 \(05:00\)/i }),
    );
    expect(screen.getByText("Bước 1 · Chần xương")).toBeInTheDocument();
    expect(screen.getByTestId("timer-clock-cooking-timer-1")).toHaveTextContent(
      "05:00",
    );

    // Move to Step 2 and start Step 2 timer (45s = 00:45, concurrent!)
    fireEvent.click(
      screen.getByRole("button", { name: /Bước tiếp theo/i }),
    );
    fireEvent.click(
      screen.getByRole("button", { name: /\+ Đặt hẹn giờ bước 2 \(00:45\)/i }),
    );
    expect(screen.getByText("Bước 2 · Ninh nước dùng")).toBeInTheDocument();
    expect(screen.getByTestId("timer-clock-cooking-timer-2")).toHaveTextContent(
      "00:45",
    );

    // Add a 3rd custom timer (5m IDLE)
    fireEvent.click(screen.getByRole("button", { name: /Timer 5 phút/i }));
    expect(screen.getByText("Hẹn giờ nhanh 5 phút")).toBeInTheDocument();

    // Simulate background tab sleep for 30s (timer callbacks paused by browser)
    setVisibilityState("hidden");
    fakeNow += 30_000;
    setVisibilityState("visible");
    act(() => {
      document.dispatchEvent(new Event("visibilitychange"));
    });

    // Authoritative remaining matches 04:30 and 00:15 immediately without drift!
    expect(screen.getByTestId("timer-clock-cooking-timer-1")).toHaveTextContent(
      "04:30",
    );
    expect(screen.getByTestId("timer-clock-cooking-timer-2")).toHaveTextContent(
      "00:15",
    );

    // Advance 20s -> Step 2 finishes (45 - 50 <= 0) while Step 1 keeps running (04:10)
    act(() => {
      fakeNow += 20_000;
      vi.advanceTimersByTime(300);
    });

    expect(screen.getByTestId("timer-clock-cooking-timer-2")).toHaveTextContent(
      "00:00",
    );
    expect(screen.getByTestId("timer-clock-cooking-timer-1")).toHaveTextContent(
      "04:10",
    );
    expect(document.title).toContain("Xong: Bước 2 · Ninh nước dùng");
    expect(screen.getAllByText(/Bước 2 · Ninh nước dùng đã hoàn tất/i)).toHaveLength(1);

    // Extra ticks + focus/visibility transitions must NEVER emit duplicate completion toast
    act(() => {
      fakeNow += 1_000;
      vi.advanceTimersByTime(1_000);
      document.dispatchEvent(new Event("visibilitychange"));
      window.dispatchEvent(new Event("focus"));
    });
    expect(screen.getAllByText(/Bước 2 · Ninh nước dùng đã hoàn tất/i)).toHaveLength(1);

    // Pause, +1m, Reset, Delete controls work cleanly on timer 1
    fireEvent.click(
      screen.getByRole("button", { name: "Tạm dừng Bước 1 · Chần xương" }),
    );
    expect(screen.getByRole("button", { name: "Tiếp tục Bước 1 · Chần xương" })).toBeInTheDocument();

    fireEvent.click(
      screen.getByRole("button", { name: "Cộng 1 phút cho Bước 1 · Chần xương" }),
    );
    expect(screen.getByTestId("timer-clock-cooking-timer-1")).toHaveTextContent(
      "05:09",
    );

    fireEvent.click(
      screen.getByRole("button", { name: "Đặt lại Bước 1 · Chần xương" }),
    );
    expect(screen.getByTestId("timer-clock-cooking-timer-1")).toHaveTextContent(
      "05:00",
    );

    fireEvent.click(
      screen.getByRole("button", { name: "Xóa đồng hồ Hẹn giờ nhanh 5 phút" }),
    );
    expect(screen.queryByText("Hẹn giờ nhanh 5 phút")).not.toBeInTheDocument();

    unmount();
    expect(clearIntervalSpy).toHaveBeenCalled();
    expect(docRemoveSpy).toHaveBeenCalledWith("visibilitychange", expect.any(Function));
    expect(winRemoveSpy).toHaveBeenCalledWith("focus", expect.any(Function));
    expect(document.title).toBe("Cookly Test");
  });

  it("handles Screen Wake Lock acquisition, release on unmount, visibility reacquire, unsupported browser, and denial cleanly", async () => {
    // 1. Unsupported browser: still renders Cooking Mode cleanly without throwing
    delete (navigator as unknown as { wakeLock?: unknown }).wakeLock;
    const unsupportedRender = renderCookingMode();
    expect(
      screen.getByRole("button", { name: "Không hỗ trợ Wake Lock" }),
    ).toBeDisabled();
    unsupportedRender.unmount();

    // 2. Supported browser: acquires on active, reacquires on visibility visible, releases on unmount
    const sentinels: Array<{
      released: boolean;
      release: ReturnType<typeof vi.fn>;
      listeners: Set<() => void>;
    }> = [];
    const releaseMock = vi.fn().mockImplementation(async () => {
      const current = sentinels[sentinels.length - 1];
      if (current) {
        current.released = true;
        current.listeners.forEach((cb) => cb());
      }
    });
    const requestMock = vi.fn().mockImplementation(async () => {
      const listeners = new Set<() => void>();
      const s = {
        released: false,
        release: releaseMock,
        listeners,
        addEventListener: (_type: string, cb: () => void) => listeners.add(cb),
        removeEventListener: (_type: string, cb: () => void) => listeners.delete(cb),
      };
      sentinels.push(s);
      return s;
    });
    Object.defineProperty(navigator, "wakeLock", {
      configurable: true,
      value: { request: requestMock },
    });

    const supportedRender = renderCookingMode();
    await waitFor(() => expect(requestMock).toHaveBeenCalledWith("screen"));
    expect(
      await screen.findByRole("button", { name: "Đang giữ sáng màn hình" }),
    ).toBeEnabled();

    // Simulate OS dropping sentinel while tab was backgrounded, then returning to foreground
    act(() => {
      const first = sentinels[0];
      first.released = true;
      first.listeners.forEach((cb) => cb());
    });
    setVisibilityState("visible");
    act(() => {
      document.dispatchEvent(new Event("visibilitychange"));
    });
    await waitFor(() => expect(requestMock).toHaveBeenCalledTimes(2));

    supportedRender.unmount();
    await waitFor(() => expect(releaseMock).toHaveBeenCalled());

    // 3. Permission rejection fails gracefully with informative notice
    const deniedRequestMock = vi
      .fn()
      .mockRejectedValue(new DOMException("Permission denied", "NotAllowedError"));
    Object.defineProperty(navigator, "wakeLock", {
      configurable: true,
      value: { request: deniedRequestMock },
    });

    renderCookingMode();
    expect(
      await screen.findByRole("button", { name: "Chưa cấp quyền Wake Lock" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/không cho phép giữ sáng màn hình tự động/i),
    ).toBeInTheDocument();
  });

  it("scales servings while keeping NULL unquantified items and loads GET /recipes/{id}/cooking-mode cleanly", async () => {
    renderCookingMode();

    expect(screen.getByText("1000 g")).toBeInTheDocument();
    expect(screen.getByText("tùy ý")).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText("Khẩu phần"), {
      target: { value: "8" },
    });
    expect(screen.getByText("Nguyên liệu (8 phần)")).toBeInTheDocument();
    expect(screen.getByText("2000 g")).toBeInTheDocument();
    expect(screen.getByText("tùy ý")).toBeInTheDocument();

    // Explicit web platform limitation notice & no server-side timer calls
    expect(screen.getByText(/Lưu ý nền tảng Web/i)).toBeInTheDocument();

    // Server page loader verifies GET /recipes/{id}/cooking-mode flow
    const sample = makeCookingModeSample();
    mockFetchPublicApiJson.mockImplementation(async (path: string) => {
      if (path.endsWith("/cooking-mode")) {
        return { ok: true, data: sample };
      }
      return {
        ok: true,
        data: {
          ...sample,
          id: sample.recipeId,
          cookingSteps: sample.steps,
          images: [],
          status: "PUBLISHED",
        },
      };
    });

    const pageElement = RecipeCookingModePage({
      params: Promise.resolve({ slug: sample.slug }),
    });
    expect(pageElement).toBeTruthy();

    const loaded = await fetchCookingModeBySlugOrId(sample.slug);
    expect(loaded.ok).toBe(true);
    expect(loaded.cookingMode?.recipeId).toBe(sample.recipeId);

    const invalidSlugResult = await fetchCookingModeBySlugOrId("invalid slug!");
    expect(invalidSlugResult.ok).toBe(false);
    expect(invalidSlugResult.fetchStatus).toBe("INVALID_SLUG");
  });
});
