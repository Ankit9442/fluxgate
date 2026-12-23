# syntax=docker/dockerfile:1
# Build from the repository root: docker build -f frontend/Dockerfile .

FROM node:24-alpine AS build
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY frontend/ ./
RUN npm run build

FROM nginxinc/nginx-unprivileged:stable-alpine
COPY frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/dist/frontend/browser /usr/share/nginx/html
# The base image already runs as this user; stated so that it cannot change unnoticed
USER 101
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --retries=6 \
    CMD wget -q --spider http://127.0.0.1:8080/ || exit 1
