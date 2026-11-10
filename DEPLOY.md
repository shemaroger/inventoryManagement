# Mapleco TAI: deploy to 178.238.237.158

Layout expected in the repo (github.com/shemaroger/inventoryManagement):
- `tai-backend/`  (+ Dockerfile.backend)
- `tai-frontend/` (+ Dockerfile.frontend, nginx-spa.conf)
- `docker-compose.prod.yml`, `.env.example` at the repo root

Check `.gitignore` excludes `.env`, `uploads/`, `target/`, `node_modules/`.

## 0. Before anything
1. DNS: A records `mapleco-tai.com` and `www.mapleco-tai.com` -> 178.238.237.158
   Check: `dig +short mapleco-tai.com`
2. Local: copy the files above into the repo, then `git add . && git commit -m "Add prod deployment" && git push`
3. Confirm the frontend reads its API base from `VITE_API_URL` (or adjust the ARG name in Dockerfile.frontend).
   If it uses a different env var or hardcodes localhost, set it to `/api`.

## 1. Clone and configure on the VPS
```bash
ssh root@178.238.237.158
cd ~ && git clone https://github.com/shemaroger/inventoryManagement.git mapleco-tai
cd mapleco-tai
cp .env.example .env
nano .env        # real DB password, JWT secret (openssl rand -hex 48), Gmail app password
```

## 2. Build and start
```bash
docker compose -f docker-compose.prod.yml up -d --build
docker logs -f mapleco_backend     # wait for Flyway V1..V27 and "Started"
```

## 3. Connect shared nginx
Add to `~/aesthetics-website/docker-compose.prod.yml`, under the `nginx` service `networks:` and under top-level `networks:`:
```yaml
      - mapleco_net
...
  mapleco_net:
    external: true
```
Quick test without recreating:
```bash
docker network connect mapleco_net aesthetics_nginx
```

## 4. Certificate (HTTP block must exist first)
Insert ONLY the port 80 server block from `nginx-mapleco-block.conf` inside `http {}` of `~/aesthetics-website/nginx/nginx.conf`, then:
```bash
docker exec aesthetics_nginx nginx -t && docker exec aesthetics_nginx nginx -s reload
certbot certonly --webroot -w /var/lib/docker/volumes/aesthetics-website_certbot_www/_data \
  -d mapleco-tai.com -d www.mapleco-tai.com
V=/var/lib/docker/volumes/aesthetics-website_certbot_certs/_data
mkdir -p $V/live $V/archive $V/renewal
cp -rL /etc/letsencrypt/live/mapleco-tai.com    $V/live/
cp -r  /etc/letsencrypt/archive/mapleco-tai.com $V/archive/
cp /etc/letsencrypt/renewal/mapleco-tai.com.conf $V/renewal/
```
Now add the two 443 blocks from `nginx-mapleco-block.conf` (also inside `http {}`), then:
```bash
docker exec aesthetics_nginx nginx -t && docker restart aesthetics_nginx
```

## 5. First admin
Option A, import local data:
```bash
# local
pg_dump -Fc --no-owner --no-acl tai_db > tai_db.dump
scp tai_db.dump root@178.238.237.158:~/
# VPS (stop backend so Flyway doesn't race)
docker stop mapleco_backend
docker exec -i mapleco_db pg_restore -U <DB_USERNAME> -d tai_db --clean --if-exists --no-owner < ~/tai_db.dump
docker start mapleco_backend
```
Option B, fresh: set `SELF_REGISTRATION_ENABLED=true` in `.env`, `docker compose -f docker-compose.prod.yml up -d backend`, register, promote via SQL
(check the real table/column names first: `\d users`), then set it back to false and recreate the backend.

## 6. Upload existing product images
```bash
# local
tar czf uploads.tgz -C tai-backend/uploads products
scp uploads.tgz root@178.238.237.158:~/
# VPS
docker cp ~/uploads.tgz mapleco_backend:/tmp/ 2>/dev/null
docker run --rm -v mapleco-tai_mapleco_uploads:/u -v ~/uploads.tgz:/u.tgz alpine \
  sh -c "tar xzf /u.tgz -C /u && chown -R 100:101 /u"
```
(Volume name is `<folder>_mapleco_uploads`; check with `docker volume ls`. Alpine's first system user in the image is typically uid 100; verify with `docker exec mapleco_backend id tai`.)

## Verify
`https://mapleco-tai.com` loads, OTP email arrives, image upload works, and `docker ps` shows all three containers healthy.

## Don't forget
- danielrukundo.com cert still needs the certbot webroot renewal.
- Never `git reset --hard` in `~/aesthetics-website` without backing up `nginx/nginx.conf`.
