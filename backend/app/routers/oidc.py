"""Login por OpenID Connect.

El proveedor solo identifica: la cuenta tiene que existir ya con el mismo
nombre de usuario (el alta sigue siendo por invitación) y a partir de ahí la
sesión es la de siempre, la cookie bk_session.

La app Android no puede hacer el login dentro de su WebView (sin passkeys ni
gestor de contraseñas), así que lo abre en el navegador del móvil. La cookie
quedaría en el navegador, no en la app: el callback devuelve en su lugar un
código de un solo uso por deep link, y la app lo canjea por su sesión
demostrando que fue ella quien empezó (reto S256, como PKCE: otra app que
intercepte el enlace no tiene el verificador).
"""

import base64
import hashlib
import logging
import re
import secrets
import time

import httpx
from authlib.integrations.starlette_client import OAuth, OAuthError
from fastapi import APIRouter, Depends, HTTPException, Request, Response
from fastapi.responses import HTMLResponse, RedirectResponse
from joserfc.errors import JoseError
from pydantic import BaseModel, Field
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ..auth import create_session, set_session_cookie
from ..config import Settings
from ..db import get_db
from ..models import User

CALLBACK_PATH = "/api/v1/auth/oidc/callback"
APP_REDIRECT = "dev.zurdi.berserk://sso"
APP_CODE_TTL_SECONDS = 120
_CHALLENGE_FORMAT = re.compile(r"[A-Za-z0-9_-]{43}")

logger = logging.getLogger("berserk.oidc")


class AppExchange(BaseModel):
    code: str = Field(max_length=128)
    verifier: str = Field(max_length=128)


def s256(verifier: str) -> str:
    digest = hashlib.sha256(verifier.encode()).digest()
    return base64.urlsafe_b64encode(digest).rstrip(b"=").decode()


def _return_to_app(query: str) -> HTMLResponse:
    # página y no un 302: Chrome puede negarse a saltar a otra app sin un
    # toque del usuario, y entonces el botón es la salida
    link = f"{APP_REDIRECT}?{query}"
    return HTMLResponse(
        f"""<!doctype html>
<html lang="es"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>berserk</title>
<style>
body{{margin:0;min-height:100dvh;display:grid;place-items:center;background:#0a0c0f;color:#e8ecef;font-family:system-ui,sans-serif}}
a{{display:inline-block;padding:14px 28px;border-radius:10px;background:#4fd8c4;color:#0a0c0f;font-weight:600;text-decoration:none}}
</style></head>
<body><a href="{link}">Volver a berserk</a>
<script>location.replace("{link}")</script></body></html>""",
        headers={"Cache-Control": "no-store", "Referrer-Policy": "no-referrer"},
    )


def create_oidc_router(settings: Settings) -> APIRouter:
    oauth = OAuth()
    sso = oauth.register(
        name="sso",
        client_id=settings.oidc_client_id,
        client_secret=settings.oidc_client_secret,
        server_metadata_url=f"{settings.oidc_issuer.rstrip('/')}/.well-known/openid-configuration",
        client_kwargs={"scope": "openid profile", "code_challenge_method": "S256"},
    )
    router = APIRouter(prefix="/auth/oidc", tags=["auth"])
    # código -> (user_id, reto, caducidad). En memoria: un solo proceso, y
    # perderlos en un reinicio solo obliga a pulsar el botón otra vez
    app_codes: dict[str, tuple[int, str, float]] = {}

    def failure(reason: str, from_app: bool):
        if from_app:
            return _return_to_app(f"error={reason}")
        return RedirectResponse(f"/login?sso={reason}")

    @router.get("/logged-out")
    def logged_out():
        # vuelta a la app Android después de cerrar la sesión en el navegador;
        # un error vacío la deja en el login sin ningún aviso
        return _return_to_app("error=")

    @router.get("/login")
    async def login(request: Request, app_challenge: str | None = None):
        request.session.pop("app_challenge", None)
        if app_challenge is not None:
            if not _CHALLENGE_FORMAT.fullmatch(app_challenge):
                raise HTTPException(status_code=422, detail="invalid_challenge")
            request.session["app_challenge"] = app_challenge
        try:
            return await sso.authorize_redirect(
                request, f"{settings.public_url.rstrip('/')}{CALLBACK_PATH}"
            )
        except (httpx.HTTPError, OAuthError) as error:
            logger.warning("proveedor OIDC no disponible: %s", error)
            return failure("failed", app_challenge is not None)

    @router.get("/callback")
    async def callback(request: Request, db: Session = Depends(get_db)):
        challenge = request.session.get("app_challenge")
        try:
            token = await sso.authorize_access_token(request)
            profile = await sso.userinfo(token=token)
        except (httpx.HTTPError, OAuthError, JoseError) as error:
            logger.warning("login OIDC fallido: %s", error)
            return failure("failed", challenge is not None)
        finally:
            request.session.clear()
        username = str(profile.get("preferred_username") or "")
        user = db.scalar(select(User).where(func.lower(User.username) == username.lower()))
        if not username or user is None:
            logger.warning("login OIDC sin cuenta para %r", username)
            return failure("unknown_user", challenge is not None)
        if challenge is not None:
            now = time.monotonic()
            for stale in [c for c, (_, _, expires) in app_codes.items() if expires < now]:
                del app_codes[stale]
            code = secrets.token_urlsafe(32)
            app_codes[code] = (user.id, challenge, now + APP_CODE_TTL_SECONDS)
            return _return_to_app(f"code={code}")
        response = RedirectResponse("/")
        set_session_cookie(response, create_session(db, user))
        return response

    @router.post("/app", status_code=204)
    def app_session(body: AppExchange, response: Response, db: Session = Depends(get_db)):
        # pop: el código se gasta aunque el verificador no cuadre
        user_id, challenge, expires = app_codes.pop(body.code, (0, "", 0.0))
        valid = expires > time.monotonic() and secrets.compare_digest(s256(body.verifier), challenge)
        user = db.get(User, user_id) if valid else None
        if user is None:
            raise HTTPException(status_code=401, detail="sso_failed")
        set_session_cookie(response, create_session(db, user))

    return router
