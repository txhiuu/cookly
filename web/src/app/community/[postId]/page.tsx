import type { Metadata } from "next";
import { CommunityPostDetailView } from "@/components/community/CommunityPostDetailView";

export const metadata: Metadata = {
  title: "Chi tiết bài chia sẻ cộng đồng — Cookly",
  description:
    "Xem hình ảnh thành phẩm, công thức liên kết và trao đổi 2 cấp cùng cộng đồng bếp nhà Cookly.",
};

export default async function CommunityPostDetailPage({
  params,
}: {
  params: Promise<{ postId: string }>;
}) {
  const { postId } = await params;
  return <CommunityPostDetailView postId={postId} />;
}
