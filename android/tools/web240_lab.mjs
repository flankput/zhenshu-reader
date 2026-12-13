import http from 'node:http';
import fs from 'node:fs';

const logPath = process.argv[2] || 'D:/阅读/artifacts/verification/2.4.0/lab-requests.log';
const port = Number(process.argv[3] || 18240);

let page3FailedOnce = false;

function logReq(urlPath, status) {
  const line = `${new Date().toISOString()} GET ${urlPath} -> ${status}\n`;
  fs.appendFileSync(logPath, line);
  process.stdout.write(line);
}

function paragraph(n, page, i) {
  return `<p>第${n}章第${page}页第${i + 1}段。晨光映在水面，旅人收起行囊，沿着河畔的小路继续向北走去。远山渐渐清晰，风吹过芦苇荡发出沙沙声响，这是一段足够用于分页切片与句级听书朗读测试的正文段落。${n}-${page}-${i}</p>`;
}

const server = http.createServer((req, res) => {
  const rawUrl = req.url || '/';
  const [urlPath, query] = rawUrl.split('?');

  if (urlPath === '/favicon.ico') {
    res.writeHead(404);
    res.end();
    return;
  }

  let status = 200;
  let body = '';

  if (urlPath === '/' || urlPath === '/index.html' || urlPath === '/booksite.html') {
    body = `
      <title>山海测试实验室 2.4.0</title>
      <h1>山海测试实验室</h1>
      <p><a href="/b/1">静态连续小说（第1章）</a></p>
      <p><a href="/b/6">静态连续小说（第6章）</a></p>
      <p><a href="/b/15">静态连续小说（第15章·末章）</a></p>
      <p><a href="/b/3">分页与缺页测试（第3章）</a></p>
      <p><a href="/dyn">动态按钮翻章站</a></p>
      <p><a href="/tts-short/1">短章听书自动连读（第1章）</a></p>
      <p><a href="/toc">完整目录（15章）</a></p>
    `;
  } else if (urlPath === '/toc') {
    const items = Array.from({ length: 15 }, (_, idx) => {
      const n = idx + 1;
      return `<p><a href="/b/${n}">第${n}章 清晨</a></p>`;
    }).join('');
    body = `<title>山海测试 - 目录</title><h1>山海测试 目录</h1>${items}`;
  } else if (urlPath === '/dyn') {
    const paras = Array.from({ length: 14 }, (_, i) => paragraph(3, 1, i)).join('');
    body = `
      <title>第3章 清晨 - 动态站测试</title>
      <h1 id="t">第3章 清晨</h1>
      <article id="content">${paras}</article>
      <button id="dynNext" onclick="t.innerText='第'+(++n)+'章 清晨';content.innerHTML='<p>新的旅程第'+n+'章，动态按钮翻章成功。</p>'+orig">下一章</button>
      <script>let n=3, orig=content.innerHTML;</script>
    `;
  } else if (urlPath === '/tts-short-toc') {
    const items = [1, 2, 3].map((n) => `<p><a href="/tts-short/${n}">第${n}章 短章听书</a></p>`).join('');
    body = `<title>短章连读测试 - 目录</title><h1>短章连读测试 目录</h1>${items}`;
  } else if (urlPath.startsWith('/tts-short/')) {
    const n = Number(urlPath.split('/')[2] || 1);
    const prevLink = n > 1 ? `<a href="/tts-short/${n - 1}">上一章</a>` : '';
    const nextLink = n < 3 ? `<a href="/tts-short/${n + 1}">下一章</a>` : '';
    const p1 = n === 1
      ? '<p>晨雾缓缓散去，渡船离开青石码头。河面平静如镜，岸边柳枝随风轻摆，远山轮廓逐渐明朗，早起的船夫收起缆绳，轻声招呼同行的旅人坐稳。这是第一短章正文，专门用于演示普通模式下网页听书整章自然朗读结束后，能够自动拉取并无缝切入下一章继续播报，同时保持页面高亮跟随与阅读进度稳定落盘。</p>'
      : n === 2
        ? '<p>渡船稳稳靠岸，岸边灯塔亮起柔和微光，石阶上还留着清晨未干的露水，远处的钟楼传来清越平稳的报时声。这是第二短章正文，已经由第一短章自然播完后自动连读切入，证明静态同源章节的听书自动跨章与进度同步链路完全畅通。听书控件持续保持前台稳定，随后还将继续播完本段进入后续章节。</p>'
        : '<p>夜色渐浓，旅人在驿站庭院停步歇息，廊下纸灯映出温润微光，远处虫鸣起伏却更显山谷安宁。这是第三短章即本组测试的最终章节，整章自然播报完毕后，网页听书应当安全停止并给出已到末章的清晰提示，不再重复拉取或残留前台媒体播放服务，确保电量与状态干净归零。</p>';
    const p2 = `<p>短章测试收尾段落第${n}章。微风穿过长廊，书页翻动轻响，整章字数稳定超过高置信正文门槛，方便在真机上快速完整播完并核验自动连读下一章、前台媒体播控状态、以及普通模式阅读进度推进结果。此处标记第${n}章顺利收束，测试链路完整清晰，静候自然播完并自动切入下一章。${n}-end</p>`;
    body = `
      <title>第${n}章 短章听书 - 短章连读测试</title>
      <h1 id="t">第${n}章 短章听书</h1>
      <article id="content">${p1}${p2}</article>
      <nav><a href="/tts-short-toc">目录</a> ${prevLink} ${nextLink}</nav>
    `;
  } else if (urlPath.startsWith('/b/')) {
    const n = Number(urlPath.split('/')[2] || 1);
    const params = new URLSearchParams(query || '');
    const page = Number(params.get('page') || 1);
    if (n === 3 && page === 3 && !page3FailedOnce) {
      page3FailedOnce = true;
      logReq(rawUrl, 504);
      res.writeHead(504, { 'Content-Type': 'text/plain;charset=utf-8' });
      res.end('Simulated 504 Gateway Timeout');
      return;
    }
    const paras = Array.from({ length: 14 }, (_, i) => paragraph(n, page, i)).join('');
    const prevLink = n > 1 ? `<a href="/b/${n - 1}">上一章</a>` : '';
    let nextLink = '';
    if (n === 3 && page < 3) {
      nextLink = `<a href="/b/3?page=${page + 1}">下一页</a>`;
    } else if (n < 15) {
      nextLink = `<a href="/b/${n + 1}">下一章</a>`;
    }
    body = `
      <title>第${n}章 清晨 - 山海测试</title>
      <h1 id="t">第${n}章 清晨</h1>
      <article id="content">${paras}</article>
      <nav><a href="/toc">目录</a> ${prevLink} ${nextLink}</nav>
    `;
  } else {
    status = 404;
    body = '<h1>Not Found</h1>';
  }

  logReq(rawUrl, status);
  res.writeHead(status, { 'Content-Type': 'text/html;charset=utf-8' });
  res.end(`<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"><style>body,button,input{font-size:20px;line-height:1.6}a{display:inline-block;margin:8px 12px}</style></head><body>${body}</body></html>`);
});

server.listen(port, '127.0.0.1', () => {
  console.log(`web240_lab listening on http://127.0.0.1:${port}`);
});
