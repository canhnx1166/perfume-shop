# Build React (Vite) thành file tĩnh, rồi nginx phục vụ + chuyển tiếp API.
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
# Biến VITE_* được ghi vào bản build (chỉ là link hiển thị, không phải bí mật)
ARG VITE_API_PUBLIC_URL=http://localhost:8080
ARG VITE_GRAFANA_URL=http://localhost:3002/d/perfume-api
ARG VITE_SITE_URL=
ENV VITE_API_PUBLIC_URL=$VITE_API_PUBLIC_URL VITE_GRAFANA_URL=$VITE_GRAFANA_URL VITE_SITE_URL=$VITE_SITE_URL
RUN npm run build

FROM nginx:1.29-alpine
# Địa chỉ backend và MinIO đọc lúc container chạy (khác Next: không cần build lại khi đổi)
ENV API_URL=http://api:8080 MEDIA_URL=http://minio:9000/perfume-images
# Ảnh nginx tự thay ${API_URL}/${MEDIA_URL} trong /etc/nginx/templates/*.template khi khởi động
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 3000
