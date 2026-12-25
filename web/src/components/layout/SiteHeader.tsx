export function SiteHeader() {
  return (
    <header className="border-b border-border-subtle bg-surface/80 backdrop-blur-sm">
      <div className="mx-auto flex max-w-6xl items-center justify-between px-6 py-4">
        <div className="flex items-baseline gap-3">
          <span className="font-serif text-2xl font-semibold tracking-tight text-text-primary">
            COOKLY
          </span>
          <span className="hidden text-sm text-text-secondary sm:inline">
            Mỗi ngày một món ngon
          </span>
        </div>
        <span className="rounded-full bg-sage-tint px-3 py-1 text-xs font-medium text-primary">
          Foundation Preview
        </span>
      </div>
    </header>
  );
}
