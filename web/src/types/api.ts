export interface PageMeta {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
}

export interface ApiResponse<T> {
  success: boolean;
  timestamp: string;
  message: string;
  data: T;
  meta?: PageMeta;
}

export interface FieldErrorDetail {
  field: string;
  message: string;
}

export interface ErrorResponsePayload {
  success: boolean;
  timestamp?: string;
  status: number;
  errorCode: string;
  message: string;
  path?: string;
  fieldErrors?: FieldErrorDetail[];
}

export interface HealthStatusPayload {
  status: string;
  service: string;
  database: string;
  activeProfile: string;
}
