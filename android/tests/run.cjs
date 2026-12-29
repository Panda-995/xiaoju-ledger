const cp = require('node:child_process')
const fs = require('node:fs')
const path = require('node:path')
const http = require('node:http')
const crypto = require('node:crypto')
const { once } = require('node:events')

const root = path.resolve(__dirname, '../..')
const dir = fs.mkdtempSync(path.join(root, '.tmp', 'hl-test-'))
const host = '127.0.0.1'
const stub = http.createServer()
const storage=new Map()
function handleDav(req, res) {
  if (req.headers.authorization !== 'Basic ' + Buffer.from('test:testPass').toString('base64')) {
    res.writeHead(401)
    return res.end()
  }
  const {data,etag}=storage.get(req.url) || {data:null,etag:0}
  const tag = '"' + etag + '"'
  if (req.method === 'GET') {
    res.writeHead(data ? 200 : 404, { ETag: tag })
    return res.end(data)
  }
  if (req.method !== 'PUT' || (data ? req.headers['if-match'] !== tag : req.headers['if-none-match'] !== '*')) {
    res.writeHead(412)
    return res.end()
  }
  let raw = ''
  req.on('data', chunk => raw += chunk)
  req.on('end', () => {
    if (!JSON.parse(raw).ciphertext) throw Error('Unencrypted DAV payload')
    storage.set(req.url,{data:raw,etag:etag+1})
    res.writeHead(201)
    res.end()
  })
}
async function run() {
  stub.listen(0, host)
  await once(stub, 'listening')
  const port = stub.address().port
  stub.close()
  await once(stub, 'close')
  const env = { ...process.env, DATA_DIR: dir, ADMIN_PASSWORD: crypto.randomBytes(16).toString('hex'),
    ADMIN_USER: 'testHL', PORT: String(port), HOST: host, SESSION_SECRET: crypto.randomUUID() }
  const app = cp.spawn(process.execPath, ['server.js'], { cwd: root, env, stdio: ['ignore','ignore','inherit'] })
  const proxy = http.createServer((req, res) => {
    if (req.url === '/test-models/models') {
      res.setHeader('Content-Type', 'application/json')
      return res.end(JSON.stringify({data: [{id: 'local-fixture'}]}))
    }
    if (req.url.startsWith('/offline/')) return req.socket.destroy()
    if (req.url.startsWith('/dav/')) return handleDav(req, res)
    const p = http.request({ hostname: host, port, path: req.url, method: req.method, headers: req.headers }, r => {
      res.writeHead(r.statusCode, r.headers)
      r.pipe(res)
    })
    p.on('error', () => { res.writeHead(502); res.end() })
    req.pipe(p)
  })
  try {
    proxy.listen(0, host)
    await once(proxy, 'listening')
    for (let j = 0; ; j++) {
      if (app.exitCode !== null || j > 70) throw Error('Test server did not start')
      if (await fetch('http://' + host + ':' + port + '/healthz').then(r=>r.ok).catch(()=>false)) break
      await new Promise(r => setTimeout(r, 170))
    }
    env.QA_URL = 'http://' + host + ':' + proxy.address().port
    const args = process.argv[2] === 'core'
      ? ['-cp', 'core;qa-json.jar', 'app.homeledger.Test', String(proxy.address().port)]
      : ['-Dfile.encoding=UTF-8','-Drobolectric.offline=true','-Drobolectric.dependency.dir=.',
         '-cp','qa;libs/*;' + env.QA_JAR + ';android-all-instrumented-15-robolectric-12650502-i7.jar',
         'org.junit.runner.JUnitCore','app.homeledger.AppQA']
    const test = cp.spawn('java', args, { env, stdio:'inherit' })
    const [code] = await once(test, 'exit')
    process.exitCode = code ?? 1
  } finally {
    app.kill()
    proxy.closeAllConnections()
    proxy.close()
  }
}
run().catch(e=>{ console.error(e); process.exitCode=1 })
