import { useMutation } from "@tanstack/react-query";
import { createContentReport } from "./report-api";
import type { CreateReportPayload } from "./types";

export function useCreateContentReportMutation() {
  return useMutation({
    mutationFn: (payload: CreateReportPayload) => createContentReport(payload),
  });
}
