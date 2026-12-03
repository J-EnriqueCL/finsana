/**
 * Lo que la app Android muestra donde la web mostraría su pantalla de acceso (docs/plan-rediseño-visual.md §4.2, R2). En la app el inicio de sesión es
 * nativo y el acceso web no puede funcionar: nunca se muestra. Textos PROVISIONALES.
 */

/** Una función que esta variante no ofrece (el control nativo la deniega). La sesión y los datos siguen como estaban. */
export function FuncionNoDisponible({ alVolver }: { alVolver: () => void }) {
  return (
    <section className="tarjeta aviso-nativo" data-funcion-no-disponible>
      <h1>No disponible aquí</h1>
      <p>Esta función no está disponible en esta versión de la app. Tus datos no cambiaron.</p>
      <p className="acciones">
        <button type="button" onClick={alVolver}>
          Volver
        </button>
      </p>
    </section>
  )
}

/** La app no pudo leer los datos al arrancar: no hay pantalla anterior a la que volver, así que se ofrece reintentar. */
export function SinDatosNativo({ alReintentar }: { alReintentar: () => void }) {
  return (
    <main className="contenido">
      <section className="tarjeta aviso-nativo" data-sin-datos>
        <h1>FinSana</h1>
        <p role="alert">No se pudieron cargar tus datos.</p>
        <p className="acciones">
          <button type="button" onClick={alReintentar}>
            Reintentar
          </button>
        </p>
      </section>
    </main>
  )
}
