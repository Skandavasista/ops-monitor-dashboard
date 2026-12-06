import { spawn, spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

const windows = process.platform === 'win32'
const frontend = fileURLToPath(new URL('../frontend/', import.meta.url))
const backend = fileURLToPath(new URL('../backend/', import.meta.url))
const npm = process.env.npm_execpath
const children = new Set()
let stopping = false

function stop(code) {
  if (stopping) return
  stopping = true
  for (const child of children) {
    if (!child.pid) continue
    if (windows) {
      spawnSync('taskkill.exe', ['/pid', String(child.pid), '/t', '/f'], { stdio: 'ignore' })
    } else {
      try {
        process.kill(-child.pid, 'SIGTERM')
      } catch (error) {
        if (error.code !== 'ESRCH') console.error(error.message)
      }
    }
  }
  process.exitCode = code
}

function run(command, args, cwd, onExit) {
  const child = spawn(command, args, { cwd, stdio: 'inherit', detached: !windows })
  children.add(child)
  child.once('error', error => {
    console.error(error.message)
    stop(1)
  })
  child.once('exit', (code, signal) => {
    if (stopping) return
    if (code === 0 && onExit) {
      children.delete(child)
      onExit()
      return
    }
    console.error(`${command} exited (${signal ?? code}).`)
    stop(code || 1)
  })
}

process.on('SIGINT', () => stop(130))
process.on('SIGTERM', () => stop(143))

function startServers() {
  if (windows) run('cmd.exe', ['/d', '/c', 'mvnw.cmd', 'spring-boot:run'], backend)
  else run('sh', ['./mvnw', 'spring-boot:run'], backend)
  run(process.execPath, [npm, 'run', 'dev'], frontend)
}

const modules = join(frontend, 'node_modules')
const stamp = join(modules, '.ops-monitor-install')
const fingerprint = createHash('sha256')
  .update([process.platform, process.arch, process.versions.modules].join(':'))
  .update(readFileSync(join(frontend, 'package.json')))
  .update(readFileSync(join(frontend, 'package-lock.json')))
  .digest('hex')
const vite = join(modules, '.bin', windows ? 'vite.cmd' : 'vite')

if (existsSync(vite) && existsSync(stamp) && readFileSync(stamp, 'utf8') === fingerprint) {
  console.log('Using existing frontend dependencies.')
  startServers()
} else {
  run(process.execPath, [npm, 'ci', '--include=dev', '--no-audit', '--no-fund'], frontend, () => {
    writeFileSync(stamp, fingerprint)
    startServers()
  })
}
