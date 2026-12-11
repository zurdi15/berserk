// SSO desde la app Android: el login corre en el navegador del móvil (con sus
// passkeys y su gestor de contraseñas) y vuelve con un código de un solo uso
// que solo canjea quien guardó el verificador. Ver routers/oidc.py.
import { exchangeAppSso, SSO_LOGIN_URL } from '@/api/auth'
import { openNativeSso } from './nativeShell'

// localStorage y no sessionStorage: Android puede matar la app mientras el
// usuario está en el navegador, y el verificador tiene que sobrevivir
const VERIFIER_KEY = 'bk:sso-verifier'

function base64url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

export async function startAppSso(): Promise<void> {
  const verifier = base64url(crypto.getRandomValues(new Uint8Array(32)))
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier))
  localStorage.setItem(VERIFIER_KEY, verifier)
  const url = new URL(`${SSO_LOGIN_URL}?app_challenge=${base64url(new Uint8Array(digest))}`, window.location.origin)
  await openNativeSso(url.href)
}

export async function finishAppSso(code: string): Promise<void> {
  const verifier = localStorage.getItem(VERIFIER_KEY) ?? ''
  localStorage.removeItem(VERIFIER_KEY)
  await exchangeAppSso(code, verifier)
}
