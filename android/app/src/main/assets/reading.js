(function (mode, rules, arg) {
  const one = s => {try { return s && document.querySelector(s) } catch (_) { return null }}
  const visible = e => e && e.getClientRects().length && getComputedStyle(e).visibility === 'visible' && getComputedStyle(e).opacity !== '0'
  const label = e => (e?.innerText || e?.getAttribute('aria-label') || '').trim()
  const selector = e => {
    const path = []
    while (e && e !== document.body && path.length < 12) {
      if (/^[a-zA-Z][\w-]{0,39}$/.test(e.id) && !/\d{5}/.test(e.id)) { path.unshift('#'+e.id); break }
      let tag=e.localName
      const cls=Array.from(e.classList).find(c=>/^[a-zA-Z][a-zA-Z_-]{1,30}$/.test(c))
      if (cls) tag+='.'+cls
      if (e.parentElement?.querySelectorAll(':scope > '+tag).length>1)
        tag+=':nth-of-type('+(Array.from(e.parentElement.children).filter(x=>x.localName===e.localName).indexOf(e)+1)+')'
      path.unshift(tag)
      e=e.parentElement
    }
    return path.join(' > ')
  }
  const actions = {next:/^(下一[章节回章節]|下章|下一話|next chapter|下回)/i,
    prev:/^(上一[章节回節]|上章|上一話|previous chapter|上回)/i,
    page:/^(下一[页頁]|下页|next page)/i, toc:/^(返回)?(章节|章節)?(目录|目錄|contents|书目)/i}
  const unsafe = /购买|付费|解锁|订阅|充值|验证|登录|支付|打赏|VIP|購買|訂閱|登入/i
  const safeButton = e => visible(e) && !e.closest('form,[disabled],[aria-disabled=true]') &&
      !unsafe.test(label(e)+' '+e.title) && label(e).length<48 && !e.hasAttribute('download')
  if (mode==='click') {
    const e=one(arg.selector)
    if (!safeButton(e) || !actions[arg.kind]?.test(label(e)) || e.matches('a[href^="http"]')) return false
    e.click()
    return true
  }
  if (mode==='pick') {
    window.__zsEnd?.()
    let current,child
    const stop=e=>{e.preventDefault();e.stopImmediatePropagation()}
    const pick=e=>{stop(e); if (!e.target.closest('input,textarea,select,form,[contenteditable]')) mark(e.target)}
    function mark(e){
      if (!e || e===document.body || e===document.documentElement) return
      current?.style.removeProperty('outline')
      current=e
      current.style.outline='3px solid #d68631'
      window.__zsChoice=selector(e)
    }
    window.__zsChoice=''
    window.__zsResize=larger=>{if(larger){child=current;mark(current?.parentElement)}else mark(child?.parentElement===current?child:current?.firstElementChild)}
    for (const evt of ['pointerdown','mousedown','pointerup','mouseup','submit']) window.addEventListener(evt,stop,true)
    window.addEventListener('click',pick,true)
    window.__zsEnd=()=>{
      current?.style.removeProperty('outline')
      for (const evt of ['pointerdown','mousedown','pointerup','mouseup','submit']) window.removeEventListener(evt,stop,true)
      window.removeEventListener('click',pick,true)
    }
    return true
  }
  if (!document.body || Array.from(document.querySelectorAll('input[type=password],input[name*=captcha],iframe[src*=captcha]')).some(visible)) return null
  const head=one('.submenu h1, #firstHeading, .chapter-title, h1, h2')
  const breadcrumb=one('.submenu h1')
  const ownTitle=breadcrumb && breadcrumb.querySelector('a') && Array.from(breadcrumb.childNodes)
    .filter(node=>node.nodeType===3).map(node=>node.textContent).join('').replace(/^\s*>\s*/,'').trim()
  const heading=(ownTitle || (head?.innerText||document.title).split(/\s*[-_|｜]\s*/)[0].split(/[>》/]/).pop().trim().replace(/\s*[（(]\d+\/\d+[)）]$/,'')).slice(0,150)
  const fingerprint=[document.body.localName,selector(head),selector(one('main,article,#content,.con,.chapter-content'))].join('|')
  const rule=rules.find(r=>r.layout===fingerprint) || {}
  const chosen=arg?.body?arg:rule
  const clean=e=>{
    if(!visible(e))return ''
    const ignore='script,style,nav,aside,footer,header,form,button,iframe,.ads,.ad,.comment,.comments,.recommend,.prenext,.noprint,.mw-editsection,.reference,table,[hidden]'
    const out=[]
    function visit(n){
      if(n.nodeType===3){out.push(n.nodeValue);return}
      if(n.nodeType!==1 || n.matches(ignore))return
      if(n.tagName==='BR'){out.push('\n');return}
      if(!visible(n) || (n.tagName==='A' && Object.values(actions).some(p=>p.test(label(n)))))return
      const block=getComputedStyle(n).display==='block'
      if(block)out.push('\n')
      n.childNodes.forEach(visit)
      if(block)out.push('\n')
    }
    visit(e)
    return out.join('').split(/\n+/).map(x=>x.trim()).filter(x=>x && x!==heading).join('\n').slice(0,400000)
  }
  const candidates=Array.from(document.querySelectorAll('.container > .con,.mw-parser-output,#chaptercontent,#chapterContent,.chapter-content,.read-content,.book-content,article,#content,.content,main,[itemprop=articleBody]')).filter(visible)
  if(!candidates.length) for(const p of document.querySelectorAll('p')) if(p.innerText?.length>30 && !candidates.includes(p.parentElement))candidates.push(p.parentElement)
  const ranked=candidates.slice(0,24).filter(e=>!candidates.some(x=>x!==e&&e.contains(x)&&label(x).length>160))
    .map(e=>[e,clean(e)]).sort((a,b)=>b[1].length-a[1].length)
  let root=one(chosen.body), text=clean(root)
  const broken=!!rule.body && text.length<80
  if(text.length<80 && !arg?.body) [root,text]=ranked[0]||[null,'']
  const gateHeading=heading.replace(/[（(]感谢[^()（）]{0,100}打赏[^()（）]{0,40}[）)]$/,'')
  if(!root || text.length<50 || text.length>=400000 || unsafe.test(gateHeading+' '+text.slice(0,100)) || /请先登录|登录后阅读|本章未解锁|订阅后阅读|请完成验证|输入验证码/.test(text))return null
  if(!arg?.body && !rule.body && ranked[1]?.[1].length>text.length*.72)return null
  const links=Array.from(document.querySelectorAll('a,button,[role=button]')).filter(safeButton)
  const result={heading,text,layout:fingerprint,body:selector(root),url:location.href}
  let stale=broken || (!rule.body && rules.length>0 && !arg?.body)
  for(const [key,re] of Object.entries(actions)){
    let e=one(chosen[key])
    if(chosen[key] && (!safeButton(e) || (!arg?.body && Object.entries(actions).some(([other,r])=>other!==key && r.test(label(e)))))){stale=true;e=null}
    if(!e)e=links.find(a=>re.test(label(a)))
    if(!e)continue
    result[key+'Sel']=selector(e)
    const link=e.getAttribute('href')
    if(link && !/^(#|javascript:)/i.test(link) && e.origin===location.origin && !e.onclick)result[key]=e.href.split('#')[0]
    else if(re.test(label(e)))result[key+'Button']=selector(e)
  }
  const title=one('meta[property="og:novel:book_name"]')?.content || label(one('.submenu h1 a,.book-name,.bookname a')) ||
    (head?.innerText?.includes('/')?head.innerText.split('/')[0]:'') ||
    document.title.split(/\s*[-_|｜]\s*/).find(x=>x && !x.includes(heading) && !/第.+[章回]/.test(x)) || ''
  if (one('.submenu h1 a') && !result.toc) result.toc=one('.submenu h1 a').href
  result.book=title.trim().slice(0,120)
  result.stale=stale
  if (location.hostname.endsWith('wikisource.org') && head?.innerText.includes('/')) {
    const prefix = head.innerText.split('/')[0] + '/'
    for (const a of links) {
      if (!a.href || a.origin!==location.origin) continue
      const path=decodeURI(a.pathname).split('/wiki/').pop()
      const n=Number(heading.match(/第(\d+)回/)?.[1])
      const m=Number(path.match(/第(\d+)回/)?.[1])
      if(path.startsWith(prefix) && Math.abs(n-m)===1) result[m>n?'next':'prev']=a.href
    }
  }
  result.high=!!(rule.body || (text.length>260 && /第.{1,14}[章回节節話]|chapter\s*\d/i.test(heading) && (result.nextSel || result.prevSel || result.pageSel || root.matches('article,.mw-parser-output')))) &&
    !stale && !root.querySelector('.comments,.comment,#comments') && root.querySelectorAll('a').length<12
  if(!arg?.body && (text.length<160 || root.querySelectorAll('a').length>20 || (!result.high && !result.nextSel && !result.prevSel && !/第.{1,14}[章回节節]|chapter/i.test(heading))))return null
  return result
})
