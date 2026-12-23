export type Role = 'OWNER' | 'MEMBER';

export interface Me {
  id: string;
  email: string;
  role: Role;
  organizationId: string;
  organizationName: string;
}

export interface Member {
  id: string;
  email: string;
  role: Role;
  createdAt: string;
}

export const ROUTE_METHODS = ['GET', 'HEAD', 'POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS'] as const;
export type RouteMethod = (typeof ROUTE_METHODS)[number];

export interface RouteInput {
  path: string;
  targetUrl: string;
  methods: RouteMethod[];
  rateLimitPerMinute: number;
  enabled: boolean;
}

export interface Route extends RouteInput {
  id: string;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface ApiKey {
  id: string;
  name: string;
  prefix: string;
  createdAt: string;
  revokedAt: string | null;
}

export interface CreatedApiKey {
  id: string;
  name: string;
  prefix: string;
  key: string;
  createdAt: string;
}

/** clientErrors already includes rateLimited. errorRate is server errors divided by requests. */
export interface Stats {
  requests: number;
  clientErrors: number;
  serverErrors: number;
  rateLimited: number;
  errorRate: number;
  p50Ms: number;
  p95Ms: number;
  p99Ms: number;
}

export interface Summary {
  from: string;
  to: string;
  totals: Stats;
  routes: { routeId: string; stats: Stats }[];
}

export interface Timeseries {
  from: string;
  to: string;
  interval: string;
  points: { start: string; stats: Stats }[];
}
