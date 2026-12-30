"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import { ApiError } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  DEFAULT_ADMIN_USER_PAGE_SIZE,
  DEFAULT_ADMIN_USER_SORT,
  fetchAdminUserById,
  fetchAdminUsers,
  replaceAdminUserRoles,
  updateAdminUserStatus,
} from "./admin-users-api";
import type {
  AdminUpdateUserRolesPayload,
  AdminUpdateUserStatusPayload,
  AdminUserListParams,
  AdminUserResponse,
} from "./types";

function escalateIfForbidden(
  error: unknown,
  onForbidden?: () => void,
): void {
  if (error instanceof ApiError && error.status === 403) {
    onForbidden?.();
  }
}

export interface UseAdminUsersQueryOptions {
  userId: string | null;
  params: AdminUserListParams;
  enabled: boolean;
  onForbidden?: () => void;
}

export function useAdminUsersQuery({
  userId,
  params,
  enabled,
  onForbidden,
}: UseAdminUsersQueryOptions) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.userList(effectiveUserId, {
      q: params.q ?? "",
      status: params.status ?? null,
      role: params.role ?? null,
      emailVerified:
        typeof params.emailVerified === "boolean"
          ? params.emailVerified
          : null,
      page: params.page ?? 0,
      size: params.size ?? DEFAULT_ADMIN_USER_PAGE_SIZE,
      sort: params.sort ?? DEFAULT_ADMIN_USER_SORT,
    }),
    queryFn: ({ signal }) => fetchAdminUsers(params, signal),
    enabled: Boolean(enabled && userId),
    staleTime: 15_000,
    gcTime: 2 * 60 * 1000,
    retry: false,
    placeholderData: (previousData) => previousData,
  });

  useEffect(() => {
    if (query.isError) {
      escalateIfForbidden(query.error, onForbidden);
    }
  }, [query.isError, query.error, onForbidden]);

  return query;
}

export function useAdminUserDetailQuery({
  userId,
  targetUserId,
  enabled,
  onForbidden,
}: {
  userId: string | null;
  targetUserId: string | null;
  enabled: boolean;
  onForbidden?: () => void;
}) {
  const effectiveUserId = userId ?? "anonymous";

  const query = useQuery({
    queryKey: queryKeys.admin.userDetail(
      effectiveUserId,
      targetUserId ?? "none",
    ),
    queryFn: ({ signal }) => fetchAdminUserById(targetUserId!, signal),
    enabled: Boolean(enabled && userId && targetUserId),
    staleTime: 0,
    gcTime: 2 * 60 * 1000,
    retry: false,
  });

  useEffect(() => {
    if (query.isError) {
      escalateIfForbidden(query.error, onForbidden);
    }
  }, [query.isError, query.error, onForbidden]);

  return query;
}

function useInvalidateAdminUserCaches(userId: string) {
  const queryClient = useQueryClient();
  return (updatedUser?: AdminUserResponse) => {
    if (updatedUser?.id) {
      queryClient.setQueryData(
        queryKeys.admin.userDetail(userId, updatedUser.id),
        updatedUser,
      );
    }
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.users(userId),
    });
    void queryClient.invalidateQueries({
      queryKey: queryKeys.admin.dashboard(),
    });
  };
}

export function useUpdateAdminUserStatusMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const syncCaches = useInvalidateAdminUserCaches(userId);

  return useMutation({
    mutationFn: ({
      targetUserId,
      payload,
    }: {
      targetUserId: string;
      payload: AdminUpdateUserStatusPayload;
    }) => updateAdminUserStatus(targetUserId, payload),
    retry: false,
    onSuccess: (updatedUser) => {
      syncCaches(updatedUser);
    },
    onError: (error) => {
      escalateIfForbidden(error, onForbidden);
    },
  });
}

export function useReplaceAdminUserRolesMutation({
  userId,
  onForbidden,
}: {
  userId: string;
  onForbidden?: () => void;
}) {
  const syncCaches = useInvalidateAdminUserCaches(userId);

  return useMutation({
    mutationFn: ({
      targetUserId,
      payload,
    }: {
      targetUserId: string;
      payload: AdminUpdateUserRolesPayload;
    }) => replaceAdminUserRoles(targetUserId, payload),
    retry: false,
    onSuccess: (updatedUser) => {
      syncCaches(updatedUser);
    },
    onError: (error) => {
      escalateIfForbidden(error, onForbidden);
    },
  });
}
