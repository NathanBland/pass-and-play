// Finds a newer version of this page, and loads its files ahead of time so that moving to it is quick.
const SCRIPT = /passandplay\.[0-9a-f]+\.js/
const WASM = /[0-9a-f]{20}\.wasm/g
const page = () => location.pathname
const current = Array.from(document.scripts, it => it.src.match(SCRIPT)?.[0]).find(Boolean)

export const pageVersion = () => document.querySelector('meta[name=version]')?.content ?? ''

/** Calls `onFound` with the new script's name and version, or with empty text if this is the newest. */
export async function findUpdate(onFound, onFail) {
    try {
        const answer = await fetch(page(), { cache: 'no-store' })
        if (!answer.ok) throw new Error(answer.status)
        const html = await answer.text()
        const script = html.match(SCRIPT)?.[0]
        if (!script) throw new Error('not this page')
        if (!current || script === current) return onFound('', '')
        const code = await load(script).then(it => it.text())
        await Promise.all((code.match(WASM) ?? []).map(name => load(name).then(it => it.arrayBuffer())))
        const version = new DOMParser().parseFromString(html, 'text/html').querySelector('meta[name=version]')?.content
        onFound(script, version ?? '')
    } catch {
        onFail()
    }
}

/** Reloads the page, unless that would only bring up the browser's error for being offline. */
export async function reload(onFail) {
    try {
        const answer = await fetch(page(), { cache: 'no-store' })
        if (!answer.ok) throw new Error(answer.status)
        location.reload()
    } catch {
        onFail()
    }
}

/** The names change with the content, so whatever the browser has already kept is right. */
async function load(name) {
    const answer = await fetch(name)
    if (!answer.ok) throw new Error(answer.status)
    return answer
}
