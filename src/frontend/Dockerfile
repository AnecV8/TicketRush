# Construction : dépendances figées par package-lock.json, tests, puis fichiers statiques dans dist/.
FROM node:22-alpine AS construction
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm test && npm run build

# Service : nginx sert l'application et renvoie /api/** vers la passerelle (ADR 0012).
FROM nginx:1.27-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=construction /app/dist /usr/share/nginx/html
EXPOSE 80
