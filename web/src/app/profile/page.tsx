import type { Metadata } from "next";
import { ProfileView } from "@/components/auth/ProfileView";

export const metadata: Metadata = {
  title: "Hồ sơ cá nhân",
  description:
    "Quản lý thông tin hồ sơ cá nhân, công thức đã lưu và phiên đăng nhập Cookly.",
};

export default function ProfilePage() {
  return <ProfileView />;
}
