FROM node:22-alpine AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund

FROM node:22-alpine AS build
WORKDIR /app
COPY --from=deps /app/node_modules ./node_modules
COPY . .
ARG NEXT_PUBLIC_SITE_URL=http://localhost:3000
ARG NEXT_PUBLIC_API_PUBLIC_URL=http://localhost:8080
# Rewrite /api/v1 và /media được ghi vào bản build, nên địa chỉ backend/MinIO phải có từ lúc build
ARG API_URL=http://api:8080
ARG MEDIA_URL=http://minio:9000/perfume-images
ENV NEXT_PUBLIC_SITE_URL=$NEXT_PUBLIC_SITE_URL NEXT_PUBLIC_API_PUBLIC_URL=$NEXT_PUBLIC_API_PUBLIC_URL \
    API_URL=$API_URL MEDIA_URL=$MEDIA_URL NEXT_TELEMETRY_DISABLED=1
RUN npx next build

FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production PORT=3000 HOSTNAME=0.0.0.0
COPY --from=build /app/.next/standalone ./
COPY --from=build /app/.next/static ./.next/static
# Bản standalone không tự kèm public/ (ảnh sản phẩm, CREDITS.md)
COPY --from=build /app/public ./public
USER node
EXPOSE 3000
CMD ["node", "server.js"]
