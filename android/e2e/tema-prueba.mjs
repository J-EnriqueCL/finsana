// Alcance C: la apariencia (sistema, claro, oscuro) PERSISTE al cerrar y reabrir la app en la variante `prueba` (Supabase SIMULADO, emulador). Se guarda por el canal
// mínimo de la app (una palabra en SharedPreferences); el almacenamiento del navegador sigue apagado. Cuentas y datos ficticios. Uso: node e2e/tema-prueba.mjs
import { Guion, afirmar, dormir } from './cdp.mjs'
import { PAQ, S, adb, cerrarPagina, cerrarSesionNativo, entrarComo, prepararTransporteSimulado } from './ayudas-prueba.mjs'

const UID_A = 'cccccccc-0000-4000-8000-0000000000a1'
const g = new Guion('Apariencia persistente (variante prueba, interfaz real, emulador)')

const p = () => S.p
const atributo = () => p().evaluar("document.documentElement.getAttribute('data-tema')")
const inicial = () => p().evaluar('window.finsanaTemaInicial')
const fondo = () => p().evaluar('getComputedStyle(document.body).backgroundColor')
const preferencias = () => adb('shell', 'run-as', PAQ, 'cat', 'shared_prefs/apariencia.xml')
const palabraGuardada = () => (preferencias().match(/<string name="tema">([^<]*)<\/string>/) ?? [])[1]

async function elegir(valor) {
  await p().evaluar(`document.querySelector('input[name=tema][value=${valor}]').click(); 1`)
  await dormir(500)
}
async function irAMas() {
  await p().e2e('click', 'Más')
  await p().esperarTexto('Apariencia')
}
/** Cierra la app del todo y la vuelve a abrir (la sesión de prueba vive en memoria: se inicia de nuevo). */
async function reabrir() {
  cerrarPagina()
  await prepararTransporteSimulado() // cierra el proceso, vuelve a activar el Supabase simulado (vive en el proceso) y abre la pantalla de acceso
  await entrarComo('ana@ejemplo.test', 'clave-ficticia-A', UID_A)
}

try {
  await g.paso('primera apertura: sigue al sistema, la app dejó la palabra «sistema» antes de pintar y el almacenamiento del navegador sigue apagado', async () => {
    adb('shell', 'pm', 'clear', PAQ)
    await prepararTransporteSimulado()
    await entrarComo('ana@ejemplo.test', 'clave-ficticia-A', UID_A)
    afirmar((await inicial()) === 'sistema', `la palabra inicial debe ser «sistema»: ${await inicial()}`)
    afirmar((await atributo()) === null, 'sin elección no debe forzarse ningún tema')
    const dom = await p().evaluar("(() => { try { localStorage.setItem('x','1'); return true } catch { return false } })()")
    afirmar(dom === false, 'el almacenamiento del navegador debe seguir apagado')
  })

  await g.paso('elegir «Oscuro» lo aplica al instante y guarda UNA palabra en las preferencias de la app', async () => {
    await irAMas()
    await elegir('oscuro')
    afirmar((await atributo()) === 'oscuro' && (await fondo()) === 'rgb(14, 21, 20)', 'debe verse oscura al instante')
    afirmar(!(await p().evaluar("!!document.querySelector('[data-tema-sin-guardar]')")), 'no debe avisar de que no se guarda: sí se guarda')
    afirmar((await palabraGuardada()) === 'oscuro', 'la app debe guardar «oscuro»: ' + preferencias())
    const entradas = [...preferencias().matchAll(/<(string|int|long|boolean|float|set)\b/g)]
    afirmar(entradas.length === 1, 'las preferencias deben tener UNA sola entrada: ' + preferencias())
    afirmar(!/ana@|cccccccc|token|refresco/i.test(preferencias()), 'nada de correo, identificadores ni tokens: ' + preferencias())
  })

  await g.paso('cerrar la app del todo y volver a abrirla: sigue oscura desde el primer momento', async () => {
    await reabrir()
    afirmar((await inicial()) === 'oscuro', `la palabra inicial debe ser «oscuro»: ${await inicial()}`)
    afirmar((await atributo()) === 'oscuro' && (await fondo()) === 'rgb(14, 21, 20)', 'debe abrir oscura')
    await irAMas()
    afirmar(await p().evaluar("document.querySelector('input[name=tema][value=oscuro]').checked"), 'la opción «Oscuro» debe verse elegida')
  })

  await g.paso('«Claro» también persiste, y «Igual que el teléfono» vuelve a seguir al sistema', async () => {
    await elegir('claro')
    afirmar((await palabraGuardada()) === 'claro', 'debe guardar «claro»')
    await reabrir()
    afirmar((await atributo()) === 'claro' && (await fondo()) === 'rgb(245, 247, 246)', 'debe abrir clara')
    await irAMas()
    await elegir('sistema')
    afirmar((await palabraGuardada()) === 'sistema', 'debe guardar «sistema»')
    await reabrir()
    afirmar((await atributo()) === null && (await inicial()) === 'sistema', 'debe abrir siguiendo al sistema')
  })

  await g.paso('cerrar sesión no borra la preferencia (es del teléfono, no de la cuenta) y la pantalla de acceso no cambia', async () => {
    await irAMas()
    await elegir('oscuro')
    await cerrarSesionNativo()
    afirmar((await palabraGuardada()) === 'oscuro', 'la preferencia debe seguir ahí tras cerrar sesión')
    await entrarComo('ana@ejemplo.test', 'clave-ficticia-A', UID_A)
    afirmar((await atributo()) === 'oscuro', 'al volver a entrar debe seguir oscura')
    await irAMas()
    await elegir('sistema')
  })
} finally {
  cerrarPagina()
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
