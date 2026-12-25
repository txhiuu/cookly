# Cookly Web Frontend & Admin Dashboard (`web/`)

> **Trạng thái:** `COMPLETED` cho phạm vi **Batch 01 – Step 2** (nền tảng Next.js, Design System & API Client đã kiểm chứng); Homepage hoàn chỉnh, Recipe Detail và Admin Dashboard sẽ triển khai ở **BATCH 03 – 05**.

---

## 1. Vai trò trong hệ sinh thái

`web/` phục vụ hai trải nghiệm trên cùng một ứng dụng Next.js:
1. **Public Website (Editorial Food Experience)**
2. **Admin Dashboard (`/admin/*` – triển khai ở Batch 04)**

---

## 2. Phiên bản & Công nghệ đã scaffold (Step 2)

- **Runtime:** Node.js `v24.14.0` (LTS), npm `11.21.0`
- **Framework:** Next.js `16.5.3` (App Router, Turbopack), React `19.3.1`, TypeScript `^5`
- **Styling:** Tailwind CSS `4.3.3` (`@tailwindcss/turbopack 4.3.3`) + COOKLY Design System tokens (`#F5EFE4`, `#87977A`, `#D9825B`, `#F0D58B`, `#302D27`)
- **Data Fetching & HTTP:** `@tanstack/react-query ^5.108.9`, `axios ^1.22.0`
- **Linting:** ESLint `^10` + `eslint-config-next 16.5.3`

---

## 3. Cấu trúc Foundation hiện tại (`src/`)

- `src/app/` – `layout.tsx` (metadata, fonts `Lora` & `Plus_Jakarta_Sans`, `QueryProvider`), `globals.css`, `page.tsx` (trang khởi đầu thương hiệu Cookly)
- `src/components/layout/` – `SiteHeader.tsx`, `SiteFooter.tsx`
- `src/components/providers/` – `QueryProvider.tsx`
- `src/components/foundation/` – `BackendHealthBadge.tsx` (probe `/api/v1/health` bằng TanStack Query + Axios)
- `src/lib/` – `env.ts`, `api-client.ts`, `query-client.ts`
- `src/features/`, `src/types/` – Thư mục giữ chỗ cho các feature từ Batch 03

---

## 4. Lệnh chạy & kiểm thử

```powershell
# Tạo env local nếu chưa có
Copy-Item .env.example .env.local

# Cài dependencies (nếu mới clone)
npm install

# Chạy development server (http://localhost:3000)
npm run dev

# Lint và production build
npm run lint
npm run build
npm run start
```
