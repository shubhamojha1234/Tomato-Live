ARG BUILD=source
FROM node:24-alpine AS source
WORKDIR /src
COPY package*.json ./
RUN npm ci --no-audit --no-fund
COPY index.html vite.config.js ./
COPY src src
COPY public public
RUN npm run build

FROM scratch AS prebuilt
COPY dist /src/dist
FROM ${BUILD} AS artifact
FROM nginx:alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=artifact --chmod=0755 /src/dist /usr/share/nginx/html
EXPOSE 80
