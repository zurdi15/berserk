"""Login por OpenID Connect.

El proveedor solo identifica: la cuenta tiene que existir ya con el mismo
nombre de usuario (el alta sigue siendo por invitación) y a partir de ahí la
sesión es la de siempre, la cookie bk_session.
"""

import logging

import httpx
from authlib.integrations.starlette_client import OAuth, OAuthError
from fastapi import APIRouter, Depends, Request
from fastapi.responses import RedirectResponse
from joserfc.errors import JoseError
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ..auth import create_session, set_session_cookie
from ..config import Settings
from ..db import get_db
from ..models import User

CALLBACK_PATH = "/api/v1/auth/oidc/callback"

logger = logging.getLogger("berserk.oidc")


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

    @router.get("/login")
    async def login(request: Request):
        try:
            return await sso.authorize_redirect(
                request, f"{settings.public_url.rstrip('/')}{CALLBACK_PATH}"
            )
        except (httpx.HTTPError, OAuthError) as error:
            logger.warning("proveedor OIDC no disponible: %s", error)
            return RedirectResponse("/login?sso=failed")

    @router.get("/callback")
    async def callback(request: Request, db: Session = Depends(get_db)):
        try:
            token = await sso.authorize_access_token(request)
            profile = await sso.userinfo(token=token)
        except (httpx.HTTPError, OAuthError, JoseError) as error:
            logger.warning("login OIDC fallido: %s", error)
            return RedirectResponse("/login?sso=failed")
        finally:
            request.session.clear()
        username = str(profile.get("preferred_username") or "")
        user = db.scalar(select(User).where(func.lower(User.username) == username.lower()))
        if not username or user is None:
            logger.warning("login OIDC sin cuenta para %r", username)
            return RedirectResponse("/login?sso=unknown_user")
        response = RedirectResponse("/")
        set_session_cookie(response, create_session(db, user))
        return response

    return router
