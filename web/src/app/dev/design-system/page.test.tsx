import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

const notFoundMock = vi.fn(() => {
  throw new Error("NEXT_HTTP_ERROR_FALLBACK;404");
});

vi.mock("next/navigation", () => ({
  notFound: () => notFoundMock(),
}));

import DesignSystemPreviewPage, { metadata } from "./page";
import { ToastProvider } from "@/components/ui/toast";

describe("/dev/design-system page guard", () => {
  afterEach(() => {
    vi.unstubAllEnvs();
    notFoundMock.mockClear();
  });

  it("marks metadata as noindex/nofollow", () => {
    expect(metadata.robots).toEqual({ index: false, follow: false });
  });

  it("triggers Next.js notFound() when NODE_ENV is production", () => {
    vi.stubEnv("NODE_ENV", "production");

    expect(() => DesignSystemPreviewPage()).toThrow(
      "NEXT_HTTP_ERROR_FALLBACK;404",
    );
    expect(notFoundMock).toHaveBeenCalledTimes(1);
  });

  it("renders design system preview in non-production environments", () => {
    vi.stubEnv("NODE_ENV", "development");

    render(
      <ToastProvider>
        <DesignSystemPreviewPage />
      </ToastProvider>,
    );

    expect(
      screen.getByRole("heading", { name: /Design System v1\.0 Preview/i }),
    ).toBeInTheDocument();
    expect(screen.getByText("#F5EFE4 • --color-background")).toBeInTheDocument();
  });
});
