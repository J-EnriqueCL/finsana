// Alcance B (S2 a S5) en el EMULADOR, con el gemelo de depuración de la variante comercial (com.finsana.app.comercial.depuracion), Supabase SIMULADO y los
// SELECTORES DE ARCHIVO REALES del sistema (DocumentsUI). Datos y cuentas ficticios (ver TransporteFalso.kt). No toca la app personal ni `prueba`.
// Cubre: textos neutros sin barra técnica, capacidades, recordatorios de exportar, la puerta de derecho (403 DERECHO_REQUERIDO) con el almacén firmado,
// la exportación legible (sin cifrar y cifrada), el descifrado y el respaldo con el aviso de restaurar en otra cuenta.
// Uso: node e2e/comercial-depuracion.mjs
import { createDecipheriv, pbkdf2Sync } from 'node:crypto'
import { createHash } from 'node:crypto'
import { mkdtempSync, readFileSync } from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { Guion, Pagina, adb, afirmar, dormir, pulsarNativo } from './cdp.mjs'

const PAQ = 'com.finsana.app.comercial.depuracion'
const AUTO = `${PAQ}/com.finsana.app.derechos.autopruebas.AutopruebasDerechosActivity`
const LANZADOR = `${PAQ}/com.finsana.app.prueba.AccesoPruebaActivity`
const PUERTO = Number(process.env.PUERTO_CDP_COMERCIAL ?? 9224)
const UID_A = 'cccccccc-0000-4000-8000-0000000000a1'
const DESCARGAS = '/sdcard/Download'
const tmp = mkdtempSync(path.join(os.tmpdir(), 'finsana-e2e-com-'))
const sha = (t) => createHash('sha256').update(t).digest('hex')
const CLAVE = 'contraseña-e2e-1'

// ------------------------------------------------------------------------------------------------ uiautomator (pantallas nativas)
function dump() {
  for (let i = 0; i < 8; i++) {
    try {
      adb('shell', 'uiautomator', 'dump', '/sdcard/ui-com.xml')
      const xml = adb('shell', 'cat', '/sdcard/ui-com.xml')
      adb('shell', 'rm', '/sdcard/ui-com.xml')
      if (xml.includes('<hierarchy')) return xml
    } catch { /* reintento */ }
  }
  throw new Error('no se pudo leer la interfaz (uiautomator)')
}
const nodos = (xml) => [...xml.matchAll(/<node ([^>]*?)\/?>/g)].map((m) => {
  const a = Object.fromEntries([...m[1].matchAll(/([\w-]+)="([^"]*)"/g)].map((x) => [x[1], x[2]]))
  const b = (a.bounds ?? '').match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/)
  return { ...a, cx: b ? (+b[1] + +b[3]) / 2 : 0, cy: b ? (+b[2] + +b[4]) / 2 : 0 }
})
const textos = (xml) => nodos(xml).map((n) => n.text).filter(Boolean).join(' | ')
const tocarNodo = (n) => adb('shell', 'input', 'tap', String(Math.round(n.cx)), String(Math.round(n.cy)))

async function esperarNativo(pred, que, ms = 25000) {
  const limite = Date.now() + ms
  let ultimo = ''
  while (Date.now() < limite) {
    try {
      const xml = dump()
      ultimo = textos(xml)
      if (pred(xml, ultimo)) return { xml, texto: ultimo }
    } catch { /* reintento */ }
    await dormir(400)
  }
  throw new Error(`No apareció: ${que}. Texto nativo actual: ${ultimo.slice(0, 900)}`)
}

async function iniciarSesionPorLaPantalla(correo, clave) {
  const { xml } = await esperarNativo((x, t) => t.split(' | ').includes('Acceso') && nodos(x).some((n) => n.class === 'android.widget.EditText' && n.enabled === 'true'), 'la pantalla de acceso neutra con los campos habilitados', 30000)
  const campos = nodos(xml).filter((n) => n.class === 'android.widget.EditText')
  afirmar(campos.length === 2, 'debía haber dos campos (correo y contraseña)')
  const vaciarYEscribir = (campo, valor) => {
    tocarNodo(campo)
    adb('shell', 'input', 'keyevent', '123')
    adb('shell', 'input', 'keyevent', ...Array(60).fill('67'))
    adb('shell', 'input', 'text', valor)
  }
  vaciarYEscribir(campos[0], correo)
  vaciarYEscribir(campos[1], clave)
  let tecladoAbierto = false
  try { tecladoAbierto = adb('shell', 'dumpsys', 'input_method').includes('mInputShown=true') } catch { /* se asume cerrado */ }
  if (tecladoAbierto) adb('shell', 'input', 'keyevent', '4')
  await dormir(700)
  const boton = nodos(dump()).find((n) => n.text === 'Iniciar sesión' && n.class === 'android.widget.Button')
  afirmar(boton, 'no se encontró el botón «Iniciar sesión»')
  tocarNodo(boton)
}

async function conectarComercial(ms = 30000) {
  const limite = Date.now() + ms
  let ultimo = 'sin intentos'
  while (Date.now() < limite) {
    try {
      const pid = adb('shell', 'pidof', PAQ)
      if (pid) {
        adb('forward', `tcp:${PUERTO}`, `localabstract:webview_devtools_remote_${pid.split(/\s+/)[0]}`)
        const paginas = await (await fetch(`http://127.0.0.1:${PUERTO}/json`)).json()
        const pagina = paginas.find((x) => x.type === 'page' && x.url.startsWith('https://appassets.androidplatform.net'))
        if (pagina) {
          const ws = new WebSocket(pagina.webSocketDebuggerUrl)
          await new Promise((res, rej) => {
            ws.addEventListener('open', res, { once: true })
            ws.addEventListener('error', () => rej(new Error('No se pudo abrir el WebSocket de CDP')), { once: true })
          })
          const pg = new Pagina(ws)
          await pg.enviar('Runtime.enable')
          return pg
        }
        ultimo = 'no hay una página de la app todavía'
      } else ultimo = 'la app no está en ejecución'
    } catch (e) { ultimo = String(e.message ?? e) }
    await dormir(500)
  }
  throw new Error(`No se pudo conectar a la WebView del gemelo comercial: ${ultimo}`)
}

const g = new Guion('Variante comercial, S2 a S5 (gemelo de depuración, Supabase simulado, selectores reales, emulador)')
let p
const cerrarPagina = () => { try { p?.cerrar() } catch { /* ya cerrada */ } p = undefined }

async function esperarInicio(pagina, ms = 15000) {
  const limite = Date.now() + ms
  while (Date.now() < limite) {
    let t = ''
    try { t = await pagina.e2e('texto') } catch { /* cargando */ }
    if (t.includes('Registrar movimiento')) return
    if (t.includes('Vamos a ajustar FinSana a tu manera')) {
      await pagina.e2e('click', 'Configurar después')
      await pagina.esperarTexto('Registrar movimiento', ms)
      return
    }
    await dormir(150)
  }
  await pagina.esperarTexto('Registrar movimiento', 1000)
}

/** Una petición por el puente nativo REAL (el mismo canal que usa la interfaz). Devuelve {estado, cuerpo}. */
const pedir = async (metodo, url, cuerpo = null) => {
  const r = await p.evaluar(`new Promise((resolver) => {
    const puente = window.finsanaNativo
    const id = 'e2e' + Math.random().toString(36).slice(2, 10)
    const previo = puente.onmessage
    const cortar = setTimeout(() => { puente.onmessage = previo; resolver({ estado: 'timeout' }) }, 15000)
    puente.onmessage = (e) => {
      try {
        const s = JSON.parse(e.data)
        if (s.id === id) { clearTimeout(cortar); puente.onmessage = previo; resolver({ estado: s.estado, cuerpo: s.cuerpo }); return }
      } catch { /* no es nuestra */ }
      if (previo) previo(e)
    }
    puente.postMessage(JSON.stringify({ id, metodo: ${JSON.stringify(metodo)}, url: ${JSON.stringify(url)}, cuerpo: ${JSON.stringify(cuerpo)} }))
  })`)
  // El puente entrega el cuerpo como TEXTO JSON.
  let c = r.cuerpo
  if (typeof c === 'string' && c !== '') { try { c = JSON.parse(c) } catch { /* se deja el texto */ } }
  return { estado: r.estado, cuerpo: c }
}

const motivoDe = (r) => (r.cuerpo?.detalles ?? []).find((d) => d.campo === 'motivo')?.mensaje

async function irA(pestana) {
  for (let i = 0; i < 60; i++) { try { if (await p.e2e('existe', pestana)) break } catch { /* recargando */ } await dormir(250) }
  await p.e2e('click', pestana)
}
async function irARespaldo() {
  await irA('Más')
  await p.esperarTexto('Herramientas que usas de vez en cuando')
  await p.e2e('click', 'Respaldo')
  await p.esperarTexto('Respaldo y restauración')
}

const limpiarDescargas = () => adb('shell', `rm -f ${DESCARGAS}/finsana-exportacion-* ${DESCARGAS}/finsana-respaldo-*`)
const listarDescargas = () => adb('shell', 'ls', DESCARGAS).split(/\r?\n/).map((x) => x.trim()).filter(Boolean)
function traer(prefijo) {
  const nombre = listarDescargas().filter((n) => n.startsWith(prefijo)).sort().pop()
  afirmar(nombre, `no se encontró un archivo «${prefijo}…» en Descargas; hay: ${listarDescargas().join(', ')}`)
  const local = path.join(tmp, nombre)
  adb('pull', `${DESCARGAS}/${nombre}`, local)
  return { nombre, bytes: readFileSync(local) }
}
function descifrarEnNodo(bytes, contrasena) {
  const m = JSON.parse(bytes.toString('utf8'))
  afirmar(m.formato === 'finsana-exportacion-cifrada' && m.version === 1 && m.kdf === 'PBKDF2WithHmacSHA256' && m.cifrado === 'AES-256-GCM', 'encabezado del cifrado inesperado')
  const clave = pbkdf2Sync(Buffer.from(contrasena, 'utf8'), Buffer.from(m.sal, 'base64'), m.iteraciones, 32, 'sha256')
  const datos = Buffer.from(m.datos, 'base64')
  const d = createDecipheriv('aes-256-gcm', clave, Buffer.from(m.nonce, 'base64'))
  d.setAAD(Buffer.from('finsana-exportacion-cifrada:1'))
  d.setAuthTag(datos.subarray(datos.length - 16))
  return Buffer.concat([d.update(datos.subarray(0, datos.length - 16)), d.final()])
}

// ------------------------------------------------------------------------------------------------ guion
async function main() {
  adb('shell', 'am', 'force-stop', PAQ)
  adb('shell', 'pm', 'clear', PAQ)
  limpiarDescargas()

  await g.paso('arranque limpio: transporte simulado y pantalla de acceso con textos neutros (sin «prueba técnica»)', async () => {
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'transporte-falso')
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    const { texto } = await esperarNativo((_x, t) => t.split(' | ').includes('Acceso') && t.includes('Iniciar sesión'), 'la pantalla de acceso', 30000)
    afirmar(!texto.includes('prueba técnica') && !texto.includes('variante de prueba'), 'la pantalla no debe hablar de prueba técnica')
  })

  await g.paso('Ana inicia sesión: barra nativa con su correo y SIN barra técnica; el frontend recibe las capacidades de la variante comercial', async () => {
    await iniciarSesionPorLaPantalla('ana@ejemplo.test', 'clave-ficticia-A')
    const { texto } = await esperarNativo((_x, t) => t.includes('Cerrar sesión') && t.includes('ana@ejemplo.test'), 'la pantalla de datos con su barra nativa', 30000)
    afirmar(!texto.includes('ID técnico'), 'la comercial no debe mostrar la barra técnica')
    afirmar(!texto.includes(UID_A), 'nunca debe mostrar el UID')
    p = await conectarComercial()
    await esperarInicio(p)
    const c = JSON.parse(await p.evaluar('JSON.stringify(window.finsanaCapacidades === undefined ? null : window.finsanaCapacidades)'))
    afirmar(c && c.personalizacion === true && c.exportacion === true && c.derechos === true, 'capacidades inesperadas: ' + JSON.stringify(c))
  })

  await g.paso('recordatorio del primer acceso en Inicio; «Más tarde» lo oculta y en «Más» consta que aún no se exportó', async () => {
    await irA('Inicio')
    await p.esperarTexto('Haz una copia ahora', 10000)
    await p.e2e('click', 'Más tarde')
    await p.esperarSinTexto('Haz una copia ahora', 10000)
    await irA('Más')
    await p.esperarTexto('Todavía no has exportado tus datos.', 10000)
  })

  await g.paso('lo libre sigue libre sin derecho: registrar un activo, leer análisis y consultar la exportación', async () => {
    await irA('Patrimonio')
    await p.esperarTexto('Aquí registras tus saldos')
    await p.e2e('click', 'Activos y reserva')
    await p.e2e('click', 'Nuevo activo')
    await p.esperarTexto('Nuevo activo')
    await p.e2e('llenar', 'Nombre', 'Caja comercial e2e')
    await p.e2e('elegir', 'Tipo', 'LIQUIDO')
    await p.e2e('llenar', 'Valor', '321.00')
    await p.e2e('click', 'Guardar')
    await p.esperarTexto('Caja comercial e2e')
    const lec = await pedir('GET', '/api/v1/periodos/2026-10/analisis')
    afirmar(lec.estado === 200, 'leer análisis debe ser libre: ' + lec.estado)
    const ex = await pedir('GET', '/api/v1/exportacion/estado')
    afirmar(ex.estado === 200 && ex.cuerpo.fase === 'INACTIVO', 'estado de la exportación: ' + JSON.stringify(ex))
  })

  await g.paso('S5 sin derecho: GET /derecho dice sin derecho y crear un análisis responde 403 DERECHO_REQUERIDO ANTES de tocar nada', async () => {
    const d = await pedir('GET', '/api/v1/derecho')
    afirmar(d.estado === 200 && d.cuerpo.vigente === false && d.cuerpo.motivo === 'SIN_DERECHO', 'GET /derecho: ' + JSON.stringify(d))
    const textoD = JSON.stringify(d.cuerpo)
    afirmar(!textoD.includes('@') && !textoD.includes(UID_A) && !textoD.includes(sha(UID_A)), 'GET /derecho no debe traer correo ni identificadores')
    const a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado === 403 && a.cuerpo.codigo === 'DERECHO_REQUERIDO' && motivoDe(a) === 'SIN_DERECHO', 'POST análisis sin derecho: ' + JSON.stringify(a))
    const otro = await pedir('POST', '/api/v1/periodos/2020-01/analisis')
    afirmar(otro.estado === 403, 'la puerta va antes que cualquier validación del periodo: ' + otro.estado)
    for (const ruta of ['/api/v1/derecho/comprar', '/api/v1/derecho/restaurar']) {
      const x = await pedir('POST', ruta)
      afirmar(x.estado !== 404 && x.estado !== 401, `${ruta} existe desde S8 (sesión válida, cuerpo vacío no es 404 ni 401): ${x.estado}`)
    }
  })

  await g.paso('S4 con derecho concedido en el almacén real firmado: la puerta se abre; sin confirmar hace 8 días, se cierra; sin archivo, también', async () => {
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'conceder-derecho', '--es', 'uid', UID_A)
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(800)
    let d = await pedir('GET', '/api/v1/derecho')
    afirmar(d.estado === 200 && d.cuerpo.vigente === true && d.cuerpo.motivo === 'VIGENTE' && d.cuerpo.fuente === 'COMPRA_INICIAL', 'con derecho: ' + JSON.stringify(d))
    let a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado !== 403 && a.cuerpo?.codigo !== 'DERECHO_REQUERIDO', 'con derecho la puerta debe abrirse (aquí falla después por falta de datos): ' + JSON.stringify(a))
    // sin confirmar hace 8 días
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'conceder-derecho', '--es', 'uid', UID_A, '--es', 'confirmadoHaceDias', '8')
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(800)
    a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado === 403 && motivoDe(a) === 'SIN_CONFIRMAR', 'sin confirmar hace 8 días: ' + JSON.stringify(a))
    d = await pedir('GET', '/api/v1/derecho')
    afirmar(d.cuerpo.requiereConfirmar === true, 'debe invitar a confirmar')
    // lo ya creado sigue disponible
    afirmar((await pedir('GET', '/api/v1/activos')).estado === 200, 'lo ya creado sigue disponible sin derecho')
    // retirar el archivo
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'retirar-derecho', '--es', 'uid', UID_A)
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(800)
    a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado === 403 && motivoDe(a) === 'SIN_DERECHO', 'sin archivo: ' + JSON.stringify(a))
  })

  await g.paso('S4: el archivo del derecho está fuera de la base, no lleva UID ni correo y, editado, la puerta se cierra sin borrar nada', async () => {
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'conceder-derecho', '--es', 'uid', UID_A)
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(800)
    const huella = sha(UID_A)
    const ruta = `files/cuenta/derecho/derecho-${huella}.dat`
    const lista = adb('shell', 'run-as', PAQ, 'ls', 'files/cuenta/derecho').split(/\r?\n/).filter(Boolean)
    afirmar(lista.includes(`derecho-${huella}.dat`), 'no está el archivo del derecho de la cuenta: ' + lista.join(','))
    const bases = adb('shell', 'run-as', PAQ, 'ls', 'databases').split(/\r?\n/)
    afirmar(!bases.some((n) => n.includes('derecho')), 'ninguna base debe llamarse derecho')
    const crudo = adb('shell', 'run-as', PAQ, 'cat', ruta)
    const claro = Buffer.from(crudo.split('.')[0], 'base64').toString('utf8')
    afirmar(!claro.includes(UID_A) && !claro.includes('@') && !claro.includes('ana'), 'el archivo no debe llevar UID ni correo')
    let a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado !== 403, 'con el archivo íntegro la puerta se abre')
    adb('shell', 'run-as', PAQ, 'sh', '-c', `"printf X >> ${ruta}"`)
    a = await pedir('POST', '/api/v1/periodos/2026-10/analisis')
    afirmar(a.estado === 403 && motivoDe(a) === 'SIN_CONFIRMAR', 'archivo editado: ' + JSON.stringify(a))
    afirmar(adb('shell', 'run-as', PAQ, 'ls', 'files/cuenta/derecho').includes(`derecho-${huella}.dat`), 'el archivo alterado no se borra')
    adb('shell', 'am', 'start', '-n', AUTO, '--es', 'modo', 'retirar-derecho', '--es', 'uid', UID_A)
    await dormir(1500)
    adb('shell', 'am', 'start', '-n', LANZADOR)
    await dormir(800)
  })

  await g.paso('S2 exportación legible SIN cifrar: el selector «guardar» del sistema guarda un JSON legible con todo y se verifica', async () => {
    await irARespaldo()
    await p.esperarTexto('Exportación legible')
    await p.e2e('click', 'Exportar archivo legible')
    await pulsarNativo('SAVE')
    await p.esperarTexto('Exportación guardada y verificada', 20000)
    const { nombre, bytes } = traer('finsana-exportacion-')
    afirmar(nombre.endsWith('.json') && !nombre.includes('cifrado'), 'nombre inesperado ' + nombre)
    const m = JSON.parse(bytes.toString('utf8'))
    afirmar(m.formato === 'finsana-exportacion' && m.version === 1, 'formato')
    for (const s of ['deudas', 'activos', 'pasivos', 'movimientos', 'periodos', 'saldos', 'analisis', 'perfil']) afirmar(Array.isArray(m[s]), 'falta la sección ' + s)
    afirmar(m.activos.some((x) => x.nombre === 'Caja comercial e2e'), 'el activo creado debe estar en la exportación')
    afirmar(!bytes.toString('utf8').includes('usuario_id'), 'no debe haber identificadores de usuario')
    afirmar(bytes.toString('utf8').includes('\n  "activos"'), 'debe estar indentado')
    await p.esperarTexto('NO está cifrado', 5000)
    adb('shell', `rm -f ${DESCARGAS}/${nombre}`)
  })

  await g.paso('S2 exportación CIFRADA: contraseña corta o distinta se rechaza; con contraseña válida el archivo no deja ver nada y se descifra con la misma clave', async () => {
    await p.e2e('llenar', 'Contraseña (opcional, para cifrar el archivo)', 'corta')
    await p.esperarTexto('al menos 8 caracteres', 5000)
    await p.e2e('llenar', 'Contraseña (opcional, para cifrar el archivo)', CLAVE)
    await p.e2e('llenar', 'Repite la contraseña', CLAVE + 'x')
    await p.esperarTexto('no coinciden', 5000)
    await p.e2e('llenar', 'Repite la contraseña', CLAVE)
    await p.esperarTexto('no hay forma de recuperarla', 5000)
    await p.e2e('click', 'Exportar cifrado')
    await pulsarNativo('SAVE')
    await p.esperarTexto('cifrada con tu contraseña', 20000)
    const { nombre, bytes } = traer('finsana-exportacion-')
    afirmar(nombre.includes('.cifrado.json'), 'nombre inesperado ' + nombre)
    const t = bytes.toString('utf8')
    afirmar(!t.includes('Caja comercial e2e') && !t.includes('activos'), 'el archivo cifrado no debe dejar ver el contenido')
    const claro = descifrarEnNodo(bytes, CLAVE).toString('utf8')
    afirmar(JSON.parse(claro).activos.some((x) => x.nombre === 'Caja comercial e2e'), 'descifrado en Node debe traer el activo')
    let fallo = false
    try { descifrarEnNodo(bytes, CLAVE + 'x') } catch { fallo = true }
    afirmar(fallo, 'una contraseña incorrecta no debe descifrar')
    global.CIFRADO = { nombre, claro }
  })

  await g.paso('S2 descifrar dentro de la app: contraseña incorrecta no guarda nada; la correcta guarda una copia en claro idéntica', async () => {
    const { nombre, claro } = global.CIFRADO
    await p.e2e('llenar', 'Contraseña de la exportación', 'contraseña-equivocada')
    await p.e2e('click', 'Elegir exportación cifrada…')
    await pulsarNativo(nombre)
    await p.esperarTexto('contraseña es incorrecta', 20000)
    afirmar(!listarDescargas().some((n) => n.includes('descifrada')), 'con la contraseña incorrecta no debe guardarse nada')
    await p.e2e('llenar', 'Contraseña de la exportación', CLAVE)
    await p.e2e('click', 'Elegir exportación cifrada…')
    await pulsarNativo(nombre)
    await pulsarNativo('SAVE')
    await p.esperarTexto('Copia descifrada guardada', 20000)
    const { bytes } = traer('finsana-exportacion-descifrada-')
    afirmar(bytes.toString('utf8') === claro, 'la copia descifrada debe ser idéntica al JSON original')
  })

  await g.paso('respaldo interno: se exporta con archivos reales, sin cifrar y en el formato compatible; cuenta como exportación para el recordatorio', async () => {
    await p.e2e('click', 'Exportar respaldo')
    await pulsarNativo('SAVE')
    await p.esperarTexto('Respaldo guardado y verificado', 20000)
    const { bytes } = traer('finsana-respaldo-')
    const cab = JSON.parse(bytes.toString('utf8').split('\n')[0])
    afirmar(cab.formato === 'finsana-respaldo' && cab.version === 1 && cab.esquema === 4, 'encabezado del respaldo: ' + JSON.stringify(cab))
    afirmar(bytes.toString('utf8').includes('Caja comercial e2e'), 'el respaldo interno va en claro (compatible con la app personal)')
    await irA('Más')
    await p.esperarTexto('Última exportación:', 15000)
    const e = await pedir('GET', '/api/v1/exportacion/estado')
    afirmar(e.cuerpo.ultima && e.cuerpo.recordar === false, 'tras exportar no debe haber recordatorio: ' + JSON.stringify(e.cuerpo))
  })

  await g.paso('restaurar: el aviso explícito de que reemplaza TODO aunque venga de otra cuenta o de la app personal; cancelar no cambia nada', async () => {
    await irARespaldo()
    await p.esperarTexto('aunque venga de otra cuenta o de la app personal', 5000)
    const { nombre } = traer('finsana-respaldo-')
    await p.e2e('click', 'Elegir archivo de respaldo…')
    await pulsarNativo(nombre)
    await p.esperarTexto('Reemplazar mis datos con este respaldo', 20000)
    await p.e2e('click', 'Cancelar')
    await p.esperarSinTexto('Reemplazar mis datos con este respaldo', 10000)
    const act = await pedir('GET', '/api/v1/activos')
    afirmar(act.estado === 200 && JSON.stringify(act.cuerpo).includes('Caja comercial e2e'), 'cancelar no debe cambiar nada')
  })

  await g.paso('cerrar sesión limpia: las rutas de exportación y de derecho se cierran con la cuenta', async () => {
    cerrarPagina()
    await pulsarNativo('Cerrar sesión')
    await esperarNativo((_x, t) => t.includes('Iniciar sesión') && !t.includes('Cerrar sesión'), 'volver a la pantalla de acceso', 30000)
  })

}

try {
  await main()
} catch {
  // el fallo ya quedó impreso por el guion
} finally {
  cerrarPagina()
  try { limpiarDescargas() } catch { /* sin dispositivo */ }
  const ok = g.resumen()
  process.exit(ok ? 0 : 1)
}
