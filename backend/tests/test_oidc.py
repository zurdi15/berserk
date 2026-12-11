import pytest
from authlib.integrations.starlette_client import OAuthError, StarletteOAuth2App
from fastapi.responses import RedirectResponse
from fastapi.testclient import TestClient

from app.config import get_settings
from app.main import create_app

from .conftest import ADMIN, bootstrap

OIDC_ENV = {
    "BK_OIDC_ISSUER": "https://sso.example.com",
    "BK_OIDC_CLIENT_ID": "berserk",
    "BK_OIDC_CLIENT_SECRET": "secreto",
    "BK_PUBLIC_URL": "https://berserk.example.com",
}


@pytest.fixture
def make_client(engine, monkeypatch):
    def _make(**extra):
        for key, value in {**OIDC_ENV, **extra}.items():
            monkeypatch.setenv(key, value)
        get_settings.cache_clear()
        return TestClient(create_app(engine=engine), base_url="https://testserver")

    yield _make
    monkeypatch.undo()
    get_settings.cache_clear()


def fake_provider(monkeypatch, username=None, error=None):
    async def authorize_access_token(self, request, **kwargs):
        if error:
            raise OAuthError(error=error)
        return {"access_token": "x"}

    async def userinfo(self, **kwargs):
        return {"sub": "abc", "preferred_username": username}

    monkeypatch.setattr(StarletteOAuth2App, "authorize_access_token", authorize_access_token)
    monkeypatch.setattr(StarletteOAuth2App, "userinfo", userinfo)


def callback(client):
    return client.get("/api/v1/auth/oidc/callback?code=c&state=s", follow_redirects=False)


def test_sin_configurar_no_hay_sso(anon):
    status = anon.get("/api/v1/auth/status").json()
    assert status["sso"] is False
    assert status["password_login"] is True
    assert anon.get("/api/v1/auth/oidc/login").status_code == 404


def test_configurado_se_anuncia(make_client):
    status = make_client().get("/api/v1/auth/status").json()
    assert status["sso"] is True
    assert status["password_login"] is True


def test_login_redirige_al_proveedor_con_la_redirect_uri_publica(make_client, monkeypatch):
    seen = {}

    async def authorize_redirect(self, request, redirect_uri, **kwargs):
        seen["redirect_uri"] = redirect_uri
        return RedirectResponse("https://sso.example.com/authorize")

    monkeypatch.setattr(StarletteOAuth2App, "authorize_redirect", authorize_redirect)
    resp = make_client().get("/api/v1/auth/oidc/login", follow_redirects=False)
    assert resp.status_code == 307
    assert seen["redirect_uri"] == "https://berserk.example.com/api/v1/auth/oidc/callback"


def test_callback_abre_sesion_en_la_cuenta_del_mismo_nombre(make_client, monkeypatch):
    client = make_client()
    bootstrap(client)
    client.cookies.clear()
    fake_provider(monkeypatch, username=ADMIN["username"].upper())
    resp = callback(client)
    assert resp.headers["location"] == "/"
    assert client.get("/api/v1/auth/me").json()["username"] == ADMIN["username"]


def test_callback_no_crea_cuentas(make_client, monkeypatch):
    client = make_client()
    bootstrap(client)
    client.cookies.clear()
    fake_provider(monkeypatch, username="desconocido")
    assert callback(client).headers["location"] == "/login?sso=unknown_user"
    assert client.get("/api/v1/auth/me").status_code == 401


def test_callback_con_error_del_proveedor_vuelve_al_login(make_client, monkeypatch):
    client = make_client()
    fake_provider(monkeypatch, error="access_denied")
    assert callback(client).headers["location"] == "/login?sso=failed"


def test_solo_sso_cierra_el_login_por_contrasena(make_client):
    client = make_client(BK_PASSWORD_LOGIN="false")
    bootstrap(client)
    assert client.get("/api/v1/auth/status").json()["password_login"] is False
    resp = client.post("/api/v1/auth/login", json=ADMIN)
    assert resp.status_code == 403
    assert resp.json()["detail"] == "password_login_disabled"
