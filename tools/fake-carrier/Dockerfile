# Runs the fake server straight from TypeScript source (Node strips types natively).
FROM node:22-alpine
WORKDIR /app
COPY src ./src
COPY package.json ./
USER node
CMD ["node", "src/main.ts"]
