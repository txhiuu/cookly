import Link from "next/link";

export interface AdminBreadcrumbsProps {
  currentLabel: string;
}

export function AdminBreadcrumbs({ currentLabel }: AdminBreadcrumbsProps) {
  return (
    <nav
      aria-label="Breadcrumb"
      className="flex min-w-0 flex-wrap items-center gap-1.5 text-xs sm:text-sm text-text-muted"
    >
      <Link
        href="/"
        className="rounded px-1 py-0.5 transition-colors hover:text-sage-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
      >
        Cookly
      </Link>
      <span aria-hidden="true">/</span>
      <Link
        href="/admin"
        className="rounded px-1 py-0.5 transition-colors hover:text-sage-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
      >
        Admin
      </Link>
      <span aria-hidden="true">/</span>
      <strong className="truncate font-semibold text-text-primary">
        {currentLabel}
      </strong>
    </nav>
  );
}
