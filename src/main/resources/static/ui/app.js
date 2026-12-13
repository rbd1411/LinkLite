const el = id => document.getElementById(id)
const form = el('shortener')
const expiry = el('expiry')
const deadline = el('deadline')
const access = el('access')
const submit = form.querySelector('.primary')
const storageKey = 'linklite.recent'
const fields = ['url', 'androidUrl', 'iosUrl', 'launchAt', 'beforeLaunchUrl']
let legacy = JSON.parse(sessionStorage.getItem(storageKey) || '[]')
let links = []
let editing = null
let timer
let revision = 0

async function api(path, method = 'GET', body) {
  const response = await fetch('/api/links' + path, {
    method, cache: 'no-store',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  })
  const json = await response.json()
  if (!response.ok) throw new Error(json.message || 'Could not update links. Check the URL and date.')
  return json
}

function tag(container, label, style = '') {
  const span = document.createElement('span')
  span.className = style
  span.textContent = label
  container.append(span)
}

function display() {
  clearTimeout(timer)
  const items = [...links, ...legacy]
  const now = Date.now()
  const upcoming = items.flatMap(link => [link.expiresAt, link.routes?.launchAt])
    .filter(Boolean).map(Date.parse).filter(value => value > now)
  if (upcoming.length) timer = setTimeout(display, Math.min(2147483647, Math.min(...upcoming) - now + 50))
  el('links').replaceChildren()
  el('history').hidden = !items.length
  el('clear').hidden = !legacy.length
  for (const link of items) {
    const row = el('entry').content.cloneNode(true)
    const anchor = row.querySelector('a')
    const copy = row.querySelector('.copy')
    const edit = row.querySelector('.edit')
    const tags = row.querySelector('.tags')
    const until = link.expiresAt && new Date(link.expiresAt)
    const expired = until && until.getTime() <= now
    const spent = link.remainingUses === 0
    const routes = link.routes
    const scheduled = routes?.launchAt && Date.parse(routes.launchAt) > now
    tag(tags, !routes ? 'Original link' : link.maxUses === 1 ? 'One-time' : link.maxUses ? 'Limited' : 'Dynamic')
    if (expired || spent) tag(tags, expired ? 'Expired' : 'Used up', 'spent')
    else if (link.maxUses) tag(tags, link.remainingUses + ' of ' + link.maxUses + ' left', 'active')
    if (routes?.androidUrl) tag(tags, 'Android')
    if (routes?.iosUrl) tag(tags, 'iOS')
    if (scheduled) tag(tags, 'Pre-launch')
    anchor.textContent = link.shortUrl
    if (!expired && !spent) anchor.href = link.shortUrl
    else anchor.setAttribute('aria-disabled', 'true')
    const destination = scheduled ? routes.beforeLaunchUrl : routes?.url || link.url
    row.querySelector('p').textContent = destination
    row.querySelector('p').title = destination
    const dates = [scheduled && 'Launches ' + new Date(routes.launchAt).toLocaleString(),
      until ? 'Expires ' + until.toLocaleString() : 'No expiry']
    row.querySelector('small').textContent = dates.filter(Boolean).join(' · ')
    edit.hidden = !routes || !!expired || spent
    edit.onclick = () => setEdit(link)
    copy.disabled = !!expired || spent
    copy.onclick = async () => {
      try {
        await navigator.clipboard.writeText(link.shortUrl)
        copy.querySelector('span').textContent = 'Copied'
        setTimeout(() => copy.querySelector('span').textContent = 'Copy', 1600)
      } catch {
        window.prompt('Copy this link', link.shortUrl)
      }
    }
    el('links').append(row)
  }
}

function syncOptions() {
  const mode = form.elements.mode.value
  el('hint').textContent = {
    dynamic: 'Edit the destination later without changing your short link.',
    once: 'One confirmed visit. Opening the preview won’t use the link.',
    limit: 'Visitors confirm before each use. Editing keeps the same visit count.'
  }[mode]
  el('limit').disabled = el('cap').hidden = mode !== 'limit'
  deadline.disabled = deadline.hidden = !!editing || expiry.value !== 'custom'
  deadline.required = !deadline.hidden
}

function setEdit(link) {
  editing = link
  form.reset()
  el('notice').textContent = el('error').textContent = ''
  el('editing').hidden = el('cancel').hidden = !link
  access.disabled = access.hidden = el('expiry-field').hidden = !!link
  el('editing-link').textContent = link?.shortUrl || ''
  el('action').textContent = link ? 'Save changes' : 'Shorten link'
  for (const key of fields) el(key).value = link?.routes[key] || ''
  el('routing').open = !!link && fields.slice(1).some(key => link.routes[key])
  syncOptions()
  if (link) {
    form.scrollIntoView({ block: 'start' })
    el('url').focus({ preventScroll: true })
    el('url').select()
  }
}

function localTime(date) {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0,19)
}

async function refresh() {
  const current = ++revision
  try {
    const data = await api('')
    if (current !== revision) return
    if (JSON.stringify(links) !== JSON.stringify(data)) {
      links = data
      display()
    }
    submit.disabled = false
  } catch {
    if (current === revision) el('error').textContent = 'Could not load links. Refresh this page to retry.'
  }
}
access.onchange = expiry.onchange = syncOptions
el('example').onclick = () => {
  el('url').value = 'https://example.com/?source=linklite&campaign=first-demo&medium=browser'
  el('url').focus()
}
el('clear').onclick = () => { legacy = []; sessionStorage.removeItem(storageKey); display() }
el('cancel').onclick = () => setEdit(null)
el('refresh').onclick = refresh
form.addEventListener('invalid', event => {
  if (event.target.closest('details')) el('routing').open = true
}, true)

form.onsubmit = async event => {
  event.preventDefault()
  const link = editing
  const mode = form.elements.mode.value
  const routes = Object.fromEntries(fields.map(key => [key, el(key).value.trim() || null]))
  const maxUses = mode === 'limit' ? Number(el('limit').value) : mode === 'once' ? 1 : null
  const expiresAt = expiry.value === 'custom' ? deadline.value :
    Number(expiry.value) ? localTime(new Date(Date.now() + Number(expiry.value) * 3600000)) : null
  el('notice').textContent = el('error').textContent = ''
  submit.disabled = el('cancel').disabled = true
  revision++
  try {
    const data = link ? await api('/' + link.id, 'PUT', routes)
      : await api('', 'POST', { routes, maxUses, expiresAt })
    revision++
    links = [data, ...links.filter(item => item.id !== data.id)]
    setEdit(null)
    display()
    el('notice').textContent = link ? 'Destination updated. The short URL is unchanged.' : 'Your link is ready.'
    el('links').firstElementChild?.scrollIntoView({ block: 'nearest' })
  } catch (error) {
    el('error').textContent = error.message
  } finally {
    submit.disabled = el('cancel').disabled = false
  }
}
syncOptions()
display()
refresh()
window.addEventListener('focus', () => { if (!submit.disabled) refresh() })
setInterval(() => {
  if (!document.hidden && !submit.disabled && links.some(link => link.remainingUses > 0)) refresh()
}, 5000)
