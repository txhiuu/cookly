import type { StatusKind } from "@/components/ui/badge";

/**
 * Static visual fixtures exclusively for /dev/design-system.
 * Never use in production routes or treat as live backend data.
 */
function buildFoodSvgIllustration(
  bgHex: string,
  bowlHex: string,
  accentHex: string,
  label: string,
): string {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420" role="img" aria-label="${label}">
    <rect width="640" height="420" fill="${bgHex}" />
    <circle cx="320" cy="215" r="142" fill="#FFFFFF" stroke="#E9E1D5" stroke-width="6" />
    <circle cx="320" cy="215" r="112" fill="${bowlHex}" />
    <circle cx="285" cy="195" r="24" fill="${accentHex}" opacity="0.88" />
    <circle cx="348" cy="222" r="28" fill="#F0D58B" opacity="0.9" />
    <ellipse cx="324" cy="176" rx="34" ry="14" fill="#87977A" opacity="0.9" />
    <rect x="44" y="34" width="144" height="30" rx="15" fill="#FFFFFF" opacity="0.9" />
    <text x="116" y="54" text-anchor="middle" font-family="Georgia, serif" font-size="14" fill="#302D27">${label}</text>
  </svg>`;
  return `data:image/svg+xml;charset=UTF-8,${encodeURIComponent(svg)}`;
}

export interface PreviewTokenSwatch {
  name: string;
  cssVar: string;
  hex: string;
  role: string;
  swatchClass: string;
}

export const PREVIEW_COLOR_SWATCHES: readonly PreviewTokenSwatch[] = [
  {
    name: "Warm Beige",
    cssVar: "--color-background",
    hex: "#F5EFE4",
    role: "Primary Page Background",
    swatchClass: "bg-background",
  },
  {
    name: "Pure White",
    cssVar: "--color-surface",
    hex: "#FFFFFF",
    role: "Primary Content Surface",
    swatchClass: "bg-surface",
  },
  {
    name: "Soft Tint",
    cssVar: "--color-surface-tint",
    hex: "#FAF7F2",
    role: "Subtle Surface Tint",
    swatchClass: "bg-surface-tint",
  },
  {
    name: "Sage Green",
    cssVar: "--color-action-primary",
    hex: "#87977A",
    role: "Primary Action / Sage",
    swatchClass: "bg-sage",
  },
  {
    name: "Terracotta",
    cssVar: "--color-action-secondary",
    hex: "#D9825B",
    role: "Secondary Action / Accent",
    swatchClass: "bg-terracotta",
  },
  {
    name: "Butter Yellow",
    cssVar: "--color-butter",
    hex: "#F0D58B",
    role: "Editorial Highlight / Timer",
    swatchClass: "bg-butter",
  },
  {
    name: "Text Primary",
    cssVar: "--color-text-primary",
    hex: "#302D27",
    role: "Headings & Body Copy",
    swatchClass: "bg-text-primary",
  },
  {
    name: "Text Secondary",
    cssVar: "--color-text-secondary",
    hex: "#817A70",
    role: "Metadata & Captions",
    swatchClass: "bg-text-secondary",
  },
  {
    name: "Border",
    cssVar: "--color-border",
    hex: "#E9E1D5",
    role: "Dividers & Card Strokes",
    swatchClass: "bg-border",
  },
  {
    name: "Warm Brick Danger",
    cssVar: "--color-danger",
    hex: "#B84A39",
    role: "Errors & Destructive Actions",
    swatchClass: "bg-danger",
  },
];

export interface PreviewCategoryFixture {
  slug: string;
  name: string;
  countLabel: string;
  note: string;
  tone: "sage" | "terracotta" | "butter" | "neutral";
}

export const PREVIEW_CATEGORIES: readonly PreviewCategoryFixture[] = [
  {
    slug: "mon-nuoc",
    name: "Món Nước Thanh Ngọt",
    countLabel: "24 công thức",
    note: "Phở, bún, canh hầm từ xương và thảo mộc.",
    tone: "sage",
  },
  {
    slug: "bua-sang-nhanh",
    name: "Bữa Sáng Nhanh",
    countLabel: "18 công thức",
    note: "Dưới 20 phút chuẩn bị cho ngày mới nhẹ nhàng.",
    tone: "butter",
  },
  {
    slug: "mon-chay",
    name: "Bếp Xanh & Món Chay",
    countLabel: "31 công thức",
    note: "Đậm vị tự nhiên từ nấm, đậu và rau củ theo mùa.",
    tone: "terracotta",
  },
  {
    slug: "banh-va-trang-mieng",
    name: "Bánh & Tráng Miệng",
    countLabel: "14 công thức",
    note: "Ngọt dịu thủ công cho buổi trà chiều cuối tuần.",
    tone: "neutral",
  },
];

export interface PreviewRecipeFixture {
  id: string;
  title: string;
  category: string;
  summary: string;
  cookMinutes: number;
  servings: number;
  calories: number;
  difficulty: Extract<StatusKind, "EASY" | "MEDIUM" | "HARD">;
  status: Extract<StatusKind, "PUBLISHED" | "PENDING_REVIEW" | "DRAFT">;
  imageUrl: string | null;
}

export const PREVIEW_RECIPES: readonly PreviewRecipeFixture[] = [
  {
    id: "preview-1",
    title: "Phở Bò Hầm Thảo Mộc Cuối Tuần",
    category: "Món Nước",
    summary:
      "Nước dùng trong thanh ninh chậm cùng quế chi, hồi hương và gừng nướng thơm ấm.",
    cookMinutes: 90,
    servings: 4,
    calories: 485,
    difficulty: "MEDIUM",
    status: "PUBLISHED",
    imageUrl: buildFoodSvgIllustration(
      "#F5EFE4",
      "#FAF7F2",
      "#D9825B",
      "Editorial Broth",
    ),
  },
  {
    id: "preview-2",
    title: "Salad Bơ Nướng Mật Ong & Hạt Óc Chó",
    category: "Bếp Xanh",
    summary:
      "Xà lách giòn mát quyện sốt dầu ô-liu chanh vàng và bơ chín béo ngậy tự nhiên.",
    cookMinutes: 15,
    servings: 2,
    calories: 320,
    difficulty: "EASY",
    status: "PENDING_REVIEW",
    imageUrl: buildFoodSvgIllustration(
      "#EEF2EB",
      "#FFFFFF",
      "#87977A",
      "Garden Salad",
    ),
  },
  {
    id: "preview-3",
    title: "Gà Kho Gừng Caramel Nước Dừa",
    category: "Cơm Nhà",
    summary:
      "Mẫu hiển thị trạng thái fallback của CloudinaryImage khi công thức chưa có ảnh bìa.",
    cookMinutes: 35,
    servings: 3,
    calories: 540,
    difficulty: "HARD",
    status: "DRAFT",
    imageUrl: null,
  },
];
