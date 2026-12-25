import type { Metadata } from "next";
import { Lora, Plus_Jakarta_Sans } from "next/font/google";
import type { ReactNode } from "react";
import { SiteFooter } from "@/components/layout/SiteFooter";
import { SiteHeader } from "@/components/layout/SiteHeader";
import { QueryProvider } from "@/components/providers/QueryProvider";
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
    default: "Cookly – Mỗi ngày một món ngon",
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
      <body className="flex min-h-full flex-col bg-canvas text-text-primary">
        <QueryProvider>
          <SiteHeader />
          <main className="flex-1">{children}</main>
          <SiteFooter />
        </QueryProvider>
      </body>
    </html>
  );
}
