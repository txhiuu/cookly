import type { Metadata } from "next";
import { Lora, Plus_Jakarta_Sans } from "next/font/google";
import type { ReactNode } from "react";
import { SiteFooter } from "@/components/layout/SiteFooter";
import { SiteHeader } from "@/components/layout/SiteHeader";
import { AuthSessionToastSync } from "@/components/providers/AppProviders";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { QueryProvider } from "@/components/providers/QueryProvider";
import { ToastProvider } from "@/components/ui/toast";
import "./globals.css";

const editorialSerif = Lora({
  variable: "--font-serif-editorial",
  subsets: ["latin", "vietnamese"],
  weight: ["500", "600", "700"],
});

const uiSans = Plus_Jakarta_Sans({
  variable: "--font-sans-ui",
  subsets: ["latin", "vietnamese"],
  weight: ["400", "500", "600", "700"],
});

export const metadata: Metadata = {
  title: {
    default: "Cookly – Mỗi món ngon – Một câu chuyện",
    template: "%s | Cookly",
  },
  description:
    "Cookly – Smart Recipe & Cooking Platform. Nền tảng công thức nấu ăn và trợ lý vào bếp thông minh.",
};

export default function RootLayout({
  children,
}: Readonly<{
  children: ReactNode;
}>) {
  return (
    <html
      lang="vi"
      className={`${editorialSerif.variable} ${uiSans.variable} h-full antialiased`}
    >
      <body className="flex min-h-full flex-col bg-background text-text-primary">
        <a
          href="#main-content"
          className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-[var(--radius-control)] focus:bg-surface focus:px-4 focus:py-2 focus:text-sm focus:font-semibold focus:text-text-primary focus:shadow-elevated"
        >
          Chuyển đến nội dung chính
        </a>
        <QueryProvider>
          <AuthProvider>
            <ToastProvider>
              <AuthSessionToastSync />
              <SiteHeader />
              <main
                id="main-content"
                tabIndex={-1}
                className="flex-1 focus:outline-none"
              >
                {children}
              </main>
              <SiteFooter />
            </ToastProvider>
          </AuthProvider>
        </QueryProvider>
      </body>
    </html>
  );
}
