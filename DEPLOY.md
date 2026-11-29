# Deploy de produção (VM única)

Este guia coloca a API, o portal do lojista, o banco e o HTTPS no ar numa VM
Ubuntu (testado para Azure, 4 GB de RAM). Tudo roda em Docker pelo
`docker-compose.prod.yml`:

```
Internet ──► Caddy (80/443, HTTPS automático)
               ├── api.<ip>.sslip.io    ──► api (Spring Boot)  ──► postgres
               └── portal.<ip>.sslip.io ──► frontend (Next.js)
```

O banco e a API **não** ficam expostos: só o Caddy recebe conexões de fora.

> 🔒 Nada de segredo vai para o Git. A senha do banco, o Cloudinary e as chaves
> JWT ficam só no servidor (`.env` e `deploy/keys/`), e os dois já estão no
> `.gitignore`.

---

## 1. Preparar a VM no portal da Azure

1. **Liberar as portas:** VM → **Networking** (Rede) → **Add inbound port rule**.
   Crie regras de entrada para as portas **80** e **443** (TCP, origem Any).
   A **22** (SSH) normalmente já vem liberada. Não abra mais nada.
2. **Fixar o IP público:** clique no IP público da VM → **Configuration** →
   Assignment **Static** → Save. Assim o IP (e o endereço do site) não muda
   quando a VM reiniciar.
3. Anote o **IP público**. Nos exemplos abaixo ele aparece como `20.30.40.50`.

## 2. Acessar a VM

No seu computador:

```bash
ssh azureuser@20.30.40.50
```

(`azureuser` é o usuário padrão da Azure; use o que foi definido na criação.)
Todos os comandos a partir daqui são **dentro da VM**.

## 3. Instalar o Docker

```bash
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker $USER
exit
```

Entre de novo (`ssh ...`) para o grupo valer, e confira:

```bash
docker run --rm hello-world
```

## 4. Baixar os projetos

```bash
sudo mkdir -p /opt/vitryne && sudo chown $USER /opt/vitryne
cd /opt/vitryne
git clone -b dev https://github.com/Vitryne/backend.git
git clone -b dev https://github.com/Vitryne/frontend.git
cd backend
```

Os dois precisam ficar lado a lado em `/opt/vitryne` (o compose procura o portal
em `../frontend`). Se o grupo usar a `main` para a apresentação, troque `-b dev`
por `-b main` nos dois.

## 5. Gerar as chaves JWT de produção

As chaves que estão no repositório são só de desenvolvimento e são públicas.
Produção usa um par novo, gerado aqui e que nunca sai da VM:

```bash
mkdir -p deploy/keys
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out deploy/keys/app.key
openssl pkey -in deploy/keys/app.key -pubout -out deploy/keys/app.pub
chmod 600 deploy/keys/app.key
```

O compose monta essa pasta na API e aponta `JWT_PRIVATE_KEY`/`JWT_PUBLIC_KEY`
para ela automaticamente.

## 6. Criar o `.env` de produção

```bash
cp deploy/.env.prod.example .env
openssl rand -hex 24      # gera a senha do banco; copie o resultado
nano .env
```

Preencha:

| Variável | O que colocar |
| --- | --- |
| `KEY_DB_PASSWORD` | A senha gerada pelo `openssl rand -hex 24` |
| `API_DOMAIN` | `api.20-30-40-50.sslip.io` (o IP com **traços** no lugar dos pontos) |
| `PORTAL_DOMAIN` | `portal.20-30-40-50.sslip.io` |
| `CLOUDINARY_URL` | Copie do painel do Cloudinary **da conta do projeto**: Dashboard → API Keys → *API environment variable* |
| `CLOUDINARY_FOLDER` | `vitryne-prod` |

Salve no nano com `Ctrl+O`, `Enter`, `Ctrl+X`.

> O `sslip.io` é um DNS gratuito: `api.20-30-40-50.sslip.io` aponta sozinho para
> `20.30.40.50`, sem precisar comprar domínio. O Caddy usa esse nome para emitir
> o certificado HTTPS.

## 7. Subir tudo

```bash
docker compose -f docker-compose.prod.yml up -d --build
```

A primeira vez demora (5 a 10 minutos): compila a API e o portal. Acompanhe:

```bash
docker compose -f docker-compose.prod.yml ps          # todos devem ficar "running"
docker compose -f docker-compose.prod.yml logs -f api # espere "Started ApiApplication"; Ctrl+C para sair
```

## 8. Testar

- API: `https://api.20-30-40-50.sslip.io/swagger-ui.html`
- Portal: `https://portal.20-30-40-50.sslip.io` (abre o login)

O cadeado deve aparecer no navegador. No app mobile, configure a URL da API como
`https://api.20-30-40-50.sslip.io`.

---

## Atualizar depois de um merge

```bash
cd /opt/vitryne/frontend && git pull
cd /opt/vitryne/backend && git pull
docker compose -f docker-compose.prod.yml up -d --build
```

Os dados do banco ficam num volume e **não** se perdem ao atualizar. As
migrations do Flyway rodam sozinhas quando a API sobe.

## Comandos úteis

```bash
cd /opt/vitryne/backend
docker compose -f docker-compose.prod.yml logs -f caddy      # HTTPS / certificado
docker compose -f docker-compose.prod.yml logs -f frontend
docker compose -f docker-compose.prod.yml restart api
# Backup do banco (gera um .sql na pasta atual):
docker compose -f docker-compose.prod.yml exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB"' > backup.sql
```

## Se algo der errado

| Sintoma | Causa provável |
| --- | --- |
| Site não abre / sem cadeado | Portas 80 e 443 não liberadas na Azure (passo 1), ou `API_DOMAIN`/`PORTAL_DOMAIN` com o IP errado. Veja `logs caddy`. |
| API reinicia sem parar | Variável faltando no `.env` ou chaves ausentes em `deploy/keys/`. Veja `logs api`: o erro aparece nas primeiras linhas. |
| Portal abre mas não loga | O portal foi compilado com outro `API_DOMAIN`. Depois de mudar o `.env`, recompile: `docker compose -f docker-compose.prod.yml up -d --build frontend`. |
| Upload de imagem dá 503 | `CLOUDINARY_URL` vazio ou inválido no `.env`. |
| `permission denied` no Docker | Faltou sair e entrar de novo na VM depois do passo 3. |

## O que nunca fazer

- Não commitar o `.env` nem a pasta `deploy/keys/`.
- Não usar em produção as chaves de `src/main/resources/keys/dev/`.
- Não adicionar `ports` ao `postgres` ou à `api` no compose de produção.
- Depois da apresentação, se a VM não for mais usada, **exclua** a VM na Azure
  (desligar não basta para parar a cobrança de disco e IP).
