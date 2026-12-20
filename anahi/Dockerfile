# Servidor Anahí (API + web + MCP). Construir desde la carpeta anahi/:
#   docker build -t anahi .
FROM node:22-alpine
WORKDIR /app/server
COPY server/package.json server/package-lock.json ./
RUN npm ci --omit=dev
COPY server/ ./
COPY shared/ /app/shared/
ENV NODE_ENV=production PORT=8080 DATA_DIR=/data ANAHI_SHARED_DIR=/app/shared
VOLUME ["/data"]
EXPOSE 8080
USER node
CMD ["node", "--disable-warning=ExperimentalWarning", "src/index.js"]
