import type { Metadata } from "next";
import { ProfileView } from "@/components/auth/ProfileView";

export const metadata: Metadata = {
  title: "Hồ sơ cá nhân",
  description:
    "Xem thông tin tài khoản Cookly ở chế độ chỉ đọc và quản lý phiên đăng nhập trên các thiết bị.",
};

export default function ProfilePage() {
  return <ProfileView />;
}
