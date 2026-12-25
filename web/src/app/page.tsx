import { BackendHealthBadge } from "@/components/foundation/BackendHealthBadge";

const DESIGN_TOKENS = [
  { name: "Warm Beige (Background)", hex: "#F5EFE4", swatchClass: "bg-canvas" },
  { name: "Sage Green (Primary)", hex: "#87977A", swatchClass: "bg-primary" },
  { name: "Terracotta (Secondary)", hex: "#D9825B", swatchClass: "bg-secondary" },
  { name: "Butter Yellow (Accent)", hex: "#F0D58B", swatchClass: "bg-accent" },
  { name: "Espresso (Text Primary)", hex: "#302D27", swatchClass: "bg-text-primary" },
];

export default function HomePage() {
  return (
    <section className="mx-auto max-w-6xl px-6 py-14 sm:py-20">
      <div className="max-w-3xl">
        <span className="inline-flex items-center rounded-full bg-butter-tint px-3.5 py-1 text-xs font-semibold uppercase tracking-wider text-text-primary">
          Batch 01 • Step 2 • Project Scaffold
        </span>
        <h1 className="mt-5 font-serif text-4xl font-semibold tracking-tight text-text-primary sm:text-5xl">
          Cookly – Mỗi ngày một món ngon
        </h1>
        <p className="mt-4 text-base leading-relaxed text-text-secondary sm:text-lg">
          Nền tảng công thức nấu ăn và trợ lý vào bếp thông minh. Hệ thống đang
          ở giai đoạn khởi tạo kiến trúc Monorepo (Next.js App Router, Spring
          Boot Modular Monolith và PostgreSQL).
        </p>
      </div>

      <div className="mt-10 grid gap-6 md:grid-cols-2">
        <BackendHealthBadge />

        <div className="rounded-2xl border border-border-subtle bg-surface p-5 shadow-soft">
          <p className="text-xs font-semibold uppercase tracking-wider text-text-secondary">
            Confirmed Brand Palette
          </p>
          <div className="mt-4 grid grid-cols-1 gap-2.5 sm:grid-cols-2">
            {DESIGN_TOKENS.map((token) => (
              <div
                key={token.hex}
                className="flex items-center gap-3 rounded-xl border border-border-subtle p-2.5"
              >
                <span
                  className={`h-7 w-7 shrink-0 rounded-lg border border-border-subtle ${token.swatchClass}`}
                  aria-hidden="true"
                />
                <div className="min-w-0">
                  <p className="truncate text-xs font-medium text-text-primary">
                    {token.name}
                  </p>
                  <p className="text-[11px] text-text-secondary">{token.hex}</p>
                </div>
              </div>
            ))}
          </div>
        </div>
      </div>

      <div className="mt-8 rounded-2xl border border-border-subtle bg-sage-tint/70 p-5 text-sm text-text-primary">
        <span className="font-semibold">Phạm vi hiện tại:</span> Đã sẵn sàng
        nền tảng App Router, Tailwind CSS Design System, Axios Client và
        TanStack Query. Các module công thức, tìm kiếm, xác thực và Admin
        Dashboard sẽ được triển khai tuần tự từ Batch 02 đến Batch 05.
      </div>
    </section>
  );
}
