import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import {
  ApiKey,
  CreatedApiKey,
  Member,
  Role,
  Route,
  RouteInput,
  Summary,
  Timeseries,
} from './models';

@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  routes() {
    return this.http.get<Route[]>('/api/routes');
  }
  route(id: string) {
    return this.http.get<Route>(`/api/routes/${id}`);
  }
  createRoute(route: RouteInput) {
    return this.http.post<Route>('/api/routes', route);
  }
  updateRoute(id: string, route: RouteInput & { version: number }) {
    return this.http.put<Route>(`/api/routes/${id}`, route);
  }
  deleteRoute(id: string) {
    return this.http.delete<void>(`/api/routes/${id}`);
  }

  apiKeys() {
    return this.http.get<ApiKey[]>('/api/api-keys');
  }
  createApiKey(name: string) {
    return this.http.post<CreatedApiKey>('/api/api-keys', { name });
  }
  revokeApiKey(id: string) {
    return this.http.delete<void>(`/api/api-keys/${id}`);
  }

  members() {
    return this.http.get<Member[]>('/api/members');
  }
  addMember(member: { email: string; password: string; role: Role }) {
    return this.http.post<Member>('/api/members', member);
  }
  removeMember(id: string) {
    return this.http.delete<void>(`/api/members/${id}`);
  }

  summary(from: string, to: string) {
    return this.http.get<Summary>('/api/analytics/summary', { params: { from, to } });
  }
  timeseries(from: string, to: string, interval: string, routeId: string | null) {
    let params = new HttpParams({ fromObject: { from, to, interval } });
    if (routeId) {
      params = params.set('routeId', routeId);
    }
    return this.http.get<Timeseries>('/api/analytics/timeseries', { params });
  }
}
