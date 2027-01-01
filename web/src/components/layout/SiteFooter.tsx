import Link from "next/link";
import { Container } from "@/components/ui/container";

const ON_PAGE_LINKS = [
  { label: "Trang chủ", href: "/" },
  { label: "Khám phá công thức", href: "/explore" },
  { label: "Tìm kiếm công thức", href: "/search" },
  { label: "Chia sẻ công thức", href: "/recipes/new" },
  { label: "Món ngon hôm nay", href: "/#featured-recipes" },
  { label: "Danh mục món ăn", href: "/#categories" },
  { label: "Gợi ý dễ nấu mỗi ngày", href: "/#easy-recipes" },
  { label: "Vào bếp dưới 30 phút", href: "/#quick-recipes" },
] as const;

const ABOUT_SECTION_LINKS = [
  { label: "Đăng nhập", href: "/login" },
  { label: "Đăng ký tài khoản", href: "/register" },
  { label: "Hồ sơ cá nhân", href: "/profile" },
  { label: "Công thức đã lưu", href: "/favorites" },
  { label: "Trung tâm thông báo", href: "/notifications" },
  { label: "Góc thành phẩm cộng đồng", href: "/community" },
  { label: "Bản tin gợi ý vào bếp", href: "/#newsletter" },
] as const;

const KITCHEN_PLANNER_LINKS = [
  { label: "Thực đơn tuần", href: "/meal-planner" },
  { label: "Danh sách đi chợ", href: "/shopping-lists" },
] as const;

export function SiteFooter() {
  return (
    <footer className="border-t border-border bg-surface">
      <Container className="py-10 sm:py-12">
        <div className="grid gap-8 md:grid-cols-12">
          <div className="md:col-span-5">
            <Link
              href="/"
              className="inline-block font-serif text-2xl font-semibold tracking-tight text-text-primary transition-colors hover:text-sage-ink"
            >
              COOKLY
            </Link>
            <p className="mt-1.5 text-sm font-medium text-text-primary">
              Mỗi món ngon – Một câu chuyện
            </p>
            <p className="mt-3 max-w-sm text-sm leading-relaxed text-text-muted">
              Nền tảng công thức nấu ăn và trợ lý vào bếp thông minh, lưu giữ
              hương vị ấm áp cho gian bếp gia đình Việt mỗi ngày.
            </p>
          </div>

          <nav
            aria-label="Liên kết trang chủ"
            className="md:col-span-3"
          >
            <h2 className="typo-section text-text-primary">
              Khám phá Cookly
            </h2>
            <ul className="mt-3 space-y-2 text-sm">
              {ON_PAGE_LINKS.map((item) => (
                <li key={item.href}>
                  <Link
                    href={item.href}
                    className="inline-block py-0.5 text-text-muted transition-colors hover:text-sage-ink"
                  >
                    {item.label}
                  </Link>
                </li>
              ))}
            </ul>
          </nav>

          <div className="md:col-span-4 grid gap-6 sm:grid-cols-2 md:grid-cols-1">
            <div>
              <h2 className="typo-section text-text-primary">
                Thực đơn &amp; Đi chợ
              </h2>
              <ul className="mt-3 space-y-2 text-sm">
                {KITCHEN_PLANNER_LINKS.map((item) => (
                  <li key={item.href}>
                    <Link
                      href={item.href}
                      className="inline-block py-0.5 text-text-muted transition-colors hover:text-sage-ink"
                    >
                      {item.label}
                    </Link>
                  </li>
                ))}
              </ul>
            </div>

            <div>
              <h2 className="typo-section text-text-primary">
                Tài khoản &amp; Cộng đồng
              </h2>
              <ul className="mt-3 space-y-2 text-sm">
                {ABOUT_SECTION_LINKS.map((item) => (
                  <li key={item.href}>
                    <Link
                      href={item.href}
                      className="inline-block py-0.5 text-text-muted transition-colors hover:text-sage-ink"
                    >
                      {item.label}
                    </Link>
                  </li>
                ))}
              </ul>
            </div>
          </div>
        </div>

        <div className="mt-8 flex flex-col gap-2 border-t border-border pt-6 text-xs text-text-muted sm:flex-row sm:items-center sm:justify-between">
          <p>© 2026 COOKLY • Mỗi món ngon – Một câu chuyện</p>
          <p>Warm Modern Editorial Kitchen • Web Application</p>
        </div>
      </Container>
    </footer>
  );
}
