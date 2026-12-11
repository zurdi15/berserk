from functools import lru_cache
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="BK_")

    data_dir: Path = Path("/data")
    # en dev (dev.sh) se pone a 0 para que :8000 no sirva una SPA compilada obsoleta
    serve_static: bool = True
    # duración de la sesión (cookie bk_session); se renueva sola al usar la app
    session_ttl_days: int = 30
    # marcar la cookie como Secure (activar en despliegues con HTTPS)
    cookie_secure: bool = False
    # coste de bcrypt (los tests lo bajan a 4 para no pagar el coste real por hash)
    bcrypt_rounds: int = 12
    # validez de los enlaces de invitación que genera el admin
    invite_ttl_hours: int = 72
    # v0.36.0 Web Push (zurdi: "mi novia tiene iPhone y usa la app, no tiene
    # Apple Watch, no puedo pagar la cuenta de desarrollador"): el aviso de fin
    # de descanso/cardio llega por push a la PWA instalada aunque esté cerrada.
    # El par VAPID se genera solo la primera vez en data_dir/vapid.pem; el
    # subject es el contacto que los servicios push exigen en el JWT.
    push_enabled: bool = True
    vapid_subject: str = "mailto:contact@zurdi.dev"
    # SSO por OpenID Connect: solo se activa si están las cuatro. public_url es
    # la URL externa de la app, de la que sale la redirect_uri registrada en el
    # proveedor (detrás de un proxy no se puede deducir de la petición)
    oidc_issuer: str = ""
    oidc_client_id: str = ""
    oidc_client_secret: str = ""
    public_url: str = ""
    # a False el formulario desaparece y solo se entra por SSO; sin SSO
    # configurado se ignora, para no dejar la instancia sin ninguna puerta
    password_login: bool = True
    # a dónde mandar el navegador al salir para cerrar también la sesión del
    # proveedor; sin esto, el siguiente SSO vuelve a entrar sin preguntar
    oidc_logout_url: str = ""

    @property
    def oidc_enabled(self) -> bool:
        return all((self.oidc_issuer, self.oidc_client_id, self.oidc_client_secret, self.public_url))

    @property
    def password_login_enabled(self) -> bool:
        return self.password_login or not self.oidc_enabled

    @property
    def db_path(self) -> Path:
        return self.data_dir / "berserk.db"

    @property
    def db_url(self) -> str:
        return f"sqlite:///{self.db_path}"


@lru_cache
def get_settings() -> Settings:
    return Settings()
