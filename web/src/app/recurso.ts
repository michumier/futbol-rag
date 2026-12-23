import { httpResource } from '@angular/common/http';
import { DestroyRef, DOCUMENT, inject, linkedSignal } from '@angular/core';

export const ENTRE_RECARGAS_MS = 5 * 60_000;

/**
 * Un httpResource que se vuelve a pedir al volver a la pestaña (como mucho cada 5 minutos) y que
 * conserva lo último que llegó bien mientras recarga o si la recarga falla.
 */
export function recursoVivo<T>(url: () => string) {
  const recurso = httpResource<T>(url);
  const documento = inject(DOCUMENT);
  let pedido = Date.now();

  const recargar = () => {
    pedido = Date.now();
    recurso.reload();
  };
  const alCambiarVisibilidad = () => {
    if (documento.visibilityState === 'visible' && Date.now() - pedido >= ENTRE_RECARGAS_MS) {
      recargar();
    }
  };
  documento.addEventListener('visibilitychange', alCambiarVisibilidad);
  inject(DestroyRef).onDestroy(() =>
    documento.removeEventListener('visibilitychange', alCambiarVisibilidad),
  );

  const valor = linkedSignal<{ url: string; dato: T | undefined }, T | undefined>({
    source: () => ({ url: url(), dato: recurso.hasValue() ? recurso.value() : undefined }),
    computation: ({ url, dato }, antes) =>
      dato ?? (antes?.source.url === url ? antes.value : undefined),
  });

  // El fallo se mantiene durante el reintento de la misma dirección; al cambiar de dirección, no.
  const fallo = linkedSignal<
    { url: string; error: Error | undefined; cargando: boolean },
    Error | undefined
  >({
    source: () => ({ url: url(), error: recurso.error(), cargando: recurso.isLoading() }),
    computation: ({ url, error, cargando }, antes) =>
      error ?? (cargando && antes?.source.url === url ? antes.value : undefined),
  });

  return { valor: valor.asReadonly(), fallo: fallo.asReadonly(), recargar };
}
