# Cookly Web Frontend & Admin Dashboard (`web/`)

> **Trạng thái:** `COMPLETED` cho phạm vi **Batch 03 – Web Frontend Core Platform**, **Batch 04 – Admin Dashboard & Excel Import**, và **Batch 05 – Web Advanced Features** (`WP05-X1`, `WP05-5.1C`, `WP05-5.2B`, `WP05-5.3B`, `WP05-5.4B`, `WP05-Z`: **`35`** compiled Next.js routes, pass `lint`, `typecheck`, **`312/312`** Vitest tests across **`64`** files, `next build`); **Batch 06+** giữ `NOT_STARTED`.

---

## 1. Vai trò trong hệ sinh thái

`web/` phục vụ hai trải nghiệm trên cùng một ứng dụng Next.js:
1. **Public Website, User Authoring & Web Advanced Features (`COMPLETED` trong Batch 03 & Batch 05)** (`/`, `/explore`, `/search`, `/recipes/[slug]`, `/recipes/[slug]/cooking`, `/recipes/new`, `/favorites`, `/community`, `/community/[postId]`, `/meal-planner`, `/shopping-lists`, `/shopping-lists/[listId]`, `/notifications`, `/login`, `/register`, `/profile`)
2. **Admin Studio (`/admin/*` — `COMPLETED` trong Batch 04 & mở rộng Moderation Batch 05)** (`/admin`, `/admin/categories`, `/admin/ingredients`, `/admin/recipes`, `/admin/recipes/new`, `/admin/recipes/[id]`, `/admin/recipes/[id]/edit`, `/admin/recipes/[id]/history`, `/admin/recipes/review`, `/admin/recipes/review/[id]`, `/admin/moderation/reports`, `/admin/moderation/reviews/[id]`, `/admin/users`, `/admin/users/[id]`, `/admin/import`)

---

## 2. Phiên bản & Công nghệ hiện tại

- **Runtime:** Node.js `v24.14.0` (LTS), npm `11.21.0`
- **Framework:** Next.js `16.5.3` (App Router, Turbopack), React `19.3.1`, TypeScript `^5`
- **Styling:** Tailwind CSS `4.3.3` (`@tailwindcss/turbopack 4.3.3`) + COOKLY Design System tokens (`#F5EFE4`, `#87977A`, `#D9825B`, `#F0D58B`, `#302D27`, fonts `Lora` & `Plus_Jakarta_Sans`)
- **Forms, Icons & Data Fetching:** `@tanstack/react-query ^5.108.9`, `axios ^1.22.0`, `react-hook-form ^7.94.0`, `zod ^4.6.7`, `@hookform/resolvers ^7.0.29`, `lucide-react ^1.96.0`
- **Testing & Linting:** `vitest ^4.1.12`, `@testing-library/react ^16.3.3`, `@testing-library/jest-dom ^7.0.1`, `jsdom ^29.1.1`, `eslint ^10` + `eslint-config-next 16.5.3`

---

## 3. Cấu trúc chính hiện tại (`src/`)

- `src/app/` – Global App Router (`layout.tsx`, `globals.css`, `/`, `/explore`, `/search`, `/recipes/[slug]`, `/recipes/new`, `/login`, `/register`, `/profile`, `/dev/design-system`) và `13` routes `/admin/*` (`/admin`, `categories`, `ingredients`, `recipes`, `recipes/new`, `recipes/[id]`, `recipes/[id]/edit`, `recipes/[id]/history`, `recipes/review`, `recipes/review/[id]`, `users`, `users/[id]`, `import`)
- `src/components/` – `layout/` (`SiteHeader*`, `SiteFooter`, `SiteLayoutChrome`), `providers/` (`QueryProvider`, `AuthProvider`, `ToastProvider`), `ui/`, `foundation/`, `home/`, `recipes/` (discovery, detail + cooking mode/timer, publish wizard), `admin/` (`AdminShell`, `AdminAccessGate`, Dashboard, Category/Ingredient, Recipe Editor, Moderation Queue/Review/History, User Management + `409` conflict panel, Import Wizard 4 steps)
- `src/features/` – `auth/` (`token-store.ts` memory-only, `auth-api.ts`, `csrf`, single-flight & cross-tab lease coordinator), `categories/`, `media/`, `recipes/`, `admin/` (API clients & TanStack Query hooks)
- `src/lib/` – `env.ts`, `api-client.ts` (Axios + CSRF + Single-Flight Refresh), `query-client.ts`

---

## 4. Lệnh chạy & kiểm thử

```powershell
# Tạo env local nếu chưa có
Copy-Item .env.example .env.local

# Cài dependencies (nếu mới clone)
npm install

# Chạy development server (http://localhost:3000)
npm run dev

# Lint, typecheck, Vitest và production build
npm run lint
npm run typecheck
npx vitest run --maxWorkers=2
npm run build
npm run start
```
