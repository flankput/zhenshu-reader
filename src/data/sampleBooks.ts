import type { Book } from '../types';

const svg = (title: string, subtitle: string, sky: string, water: string) => `data:image/svg+xml;charset=utf-8,${encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" width="800" height="520" viewBox="0 0 800 520"><defs><linearGradient id="s" x2="0" y2="1"><stop stop-color="${sky}"/><stop offset="1" stop-color="#f7ead0"/></linearGradient></defs><rect width="800" height="520" fill="url(#s)"/><circle cx="620" cy="120" r="48" fill="#f8df9f" opacity=".9"/><path d="M0 330 L150 210 L280 315 L430 180 L620 330 L800 240 L800 520 L0 520Z" fill="#294a47" opacity=".45"/><path d="M0 370 Q220 335 400 375 T800 360 L800 520 L0 520Z" fill="${water}"/><path d="M330 375 Q400 355 470 375 L445 402 L360 402Z" fill="#20312f"/><path d="M398 302 L398 370" stroke="#20312f" stroke-width="5"/><path d="M400 307 L448 359 L400 359Z" fill="#f4e7c7"/><path d="M0 424 Q180 409 350 430 M460 450 Q620 430 800 447" fill="none" stroke="#e9dfc6" stroke-width="3" opacity=".5"/><text x="44" y="76" font-family="serif" font-size="28" fill="#20312f">${title}</text><text x="44" y="108" font-family="sans-serif" font-size="14" letter-spacing="3" fill="#20312f">${subtitle} · 合成插图</text></svg>`)}`;

const nightCover = svg('长夜行舟', 'SYNTHETIC SAMPLE', '#9eb8b2', '#426e6a');
const fogIllustration = svg('雾里的灯', '第一章 · 合成插图', '#b9c9c3', '#51706d');
const harborIllustration = svg('旧港来信', '第二章 · 合成插图', '#d7b996', '#61747a');

const longNight = `# 长夜行舟

> 阅页原型合成样例。以下人物、地点与事件均为虚构，不是用户数据。

## 第一章 雾里的灯

河水在夜里像一封没有署名的信。林舟把船系在旧柳树下，抬头看见雾里浮出一点昏黄的光。

![雾里的灯与孤舟](images/fog-lamp.svg)

他不敢喊。那盏灯太低了，低得不像码头，也不像人家，只像有人把一小片黄昏留在水面。

船头积着露水。林舟用袖口擦去，摸到祖父留下的铜哨。哨口已经发黑，吹起来却仍能越过很远的河湾。

“听见的人，就靠岸。”他轻声说。

<img src="images/harbor.svg" alt="岸边旧港的合成插图">

雾散了一线。对岸没有窗，只有一盏灯，和灯下站着的一个影子。

## 第二章 旧港来信

天亮前，林舟把信摊在船板上。纸角被水浸过，字迹仍清楚：初一午夜，旧港第三盏灯下，带铜哨来。

他不是第一次听说旧港。镇上的人说，那条水路二十年前就填了。可信纸上的墨还湿着，折痕里带着河泥的气息。

![旧港的清晨](images/harbor.svg)

船底擦过浅滩。林舟停下来，把缆绳绕在腕上。远处传来三声钟响，一声比一声慢。

他忽然明白，信里说的不是地点，而是时间。`;

const mountains = `# 山河入梦

> 阅页原型合成样例。人物与故事均为虚构。

## 第一卷 山下有信

春水初生，沈砚在山下开了一间小小的书铺。铺子没有招牌，只在门边挂了一串风铃。

![山中书铺](images/mountain-bookshop.svg)

第一位客人进来时，带着一鞋底的泥。他不买书，只问：“这里能寄信吗？”

沈砚说能。客人便把信放在柜台上，信封上写着多年以前的地名。

## 第二章 风铃响处

那天下午风很大，风铃一直没有停。沈砚把信收进抽屉，忽然觉得山上应该还有一条路。

他合上书，沿着溪水往上走。石阶被青苔覆住，尽头是一间废旧的茶棚。

茶棚里坐着一个老人，正用泉水煮茶。老人说：“你来得比信晚。”

沈砚没有问晚了多少年。他坐下，接过那杯温热的茶。

## 第三章 山中无历日

后来沈砚常去茶棚。有时带一本书，有时只带一壶水。他们很少说话，只看云从山脊这边翻到那边。

山中没有历日，只有风铃、茶色和往返的石阶。`;

const letters = `# 北境来信

> 阅页原型合成样例，所有信件与人物均为虚构。

## 第一章 雪线以北

列车停在最后一个有人烟的小站时，天已经黑了。许冬青拎着行李下车，站台尽头站着来接她的舅舅。

“路封了。”舅舅说。

“那就明天再走。”

他们回到亮着灯的小屋。窗外的雪一层层落下，把远处的路埋得很平。

## 第二章 未寄出的信

壁炉旁有一只木箱，里面全是写给同一个地址的信。最早的一封已经泛黄，最新的一封还没有封口。

许冬青认得母亲的笔迹。信里没有解释离开的原因，只写北国的冬天，写雪落在松枝上的声音。

她把信按年份排好，从最旧的一封开始读。

## 第三章 回程

清晨，雪停了。许冬青走到站台，看见第一条车辙从远处延伸过来。

她把木箱留在桌上，只带走一封信。车门关闭时，她听见风铃在身后响了一下。`;

const repair = `# 雨天修理铺

> 阅页原型合成样例短篇集，人物与故事均为虚构。

## 第一章 停摆的钟

雨从午后下到傍晚。修理铺里没有客人，只有一只停在三点十七分的钟。

沈禾拆开后盖，发现齿轮好好的，只是发条断了。她去后院找备件，回来时钟却自己走了起来。

![雨天修理铺](images/repair-shop.svg)

店里没有风，窗也关着。沈禾站在门口，看雨水沿屋檐一线线落下。

“好吧，”她对手表说，“今天算你赢。”

## 第二章 会唱歌的收音机

第二天送来一台收音机。主人说它每到午夜就唱戏，吵得整条街都睡不着。

沈禾检查了线路，没有发现毛病。她把收音机放在窗边，听见里面传来很轻的掌声。

## 第三章 晾干的午后

雨终于停了。沈禾把工具一件件擦净，挂在门后。

门口放着一把修好的伞，伞柄上系着新的丝带。她没有收钱，只在账本上画了一个小小的太阳。`;

const platform = `# 月台以南

> 阅页原型合成样例，人物与故事均为虚构。

## 第一章 慢车

去南边的慢车每天只有一班。江屿提着帆布包，在开车前十分钟登上车。

![月台以南](images/south-platform.svg)

他对面的老人抱着一盆白兰。列车经过隧道时，花香混着煤气味，短暂地填满车厢。

“去哪一站？”老人问。

“没有想好。”江屿说。

老人点点头，像觉得这是最正常的回答。

## 第二章 小站面馆

车在一个没有名气的小站停下。江屿下车，走进站前唯一的面馆。

老板娘煮了两碗面，一碗放在他面前，一碗放在对面。对面坐着一个正在画地图的年轻人。

地图上没有城市，只有一条河和很多桥。

## 第三章 桥的那边

傍晚，江屿走过最长的一座桥。桥下河水缓缓流动，远处亮起第一排灯。

他忽然知道下一站该在哪里了。`;

export const sampleBooks: Book[] = [
  { id: 'sample-long-night', title: '长夜行舟', author: '阅页合成样例', content: longNight, format: 'md', description: '雾里的灯，忽然亮了一瞬。', cover: nightCover, source: 'sample', isSample: true, addedAt: 4, progress: 37, currentChapter: 1, chapterCount: 2, status: 'saved' },
  { id: 'sample-mountains', title: '山河入梦', author: '阅页合成样例', content: mountains, format: 'md', description: '山中无历日，风铃响处有人等信。', cover: svg('山河入梦', 'SYNTHETIC SAMPLE', '#d8e5dd', '#9db9a9'), source: 'sample', isSample: true, addedAt: 3, progress: 62, currentChapter: 1, chapterCount: 3, status: 'saved' },
  { id: 'sample-letters', title: '北境来信', author: '阅页合成样例', content: letters, format: 'md', description: '雪线以北，有一箱迟到多年的信。', cover: svg('北境来信', 'SYNTHETIC SAMPLE', '#cedfe4', '#7d99a3'), source: 'sample', isSample: true, addedAt: 2, progress: 100, currentChapter: 3, chapterCount: 3, status: 'saved' },
  { id: 'sample-repair', title: '雨天修理铺', author: '阅页合成样例', content: repair, format: 'md', description: '雨天里，总有些小东西重新走动。', cover: svg('雨天修理铺', 'SYNTHETIC SAMPLE', '#ebd3c2', '#b7886f'), source: 'sample', isSample: true, addedAt: 1, progress: 0, currentChapter: 1, chapterCount: 3, status: 'saved' },
  { id: 'sample-platform', title: '月台以南', author: '阅页合成样例', content: platform, format: 'md', description: '一张没有城市的地图，带他去下一站。', cover: svg('月台以南', 'SYNTHETIC SAMPLE', '#e8dca8', '#b3a56b'), source: 'sample', isSample: true, addedAt: 0, progress: 18, currentChapter: 1, chapterCount: 3, status: 'saved' },
];

export const SAMPLE_BOOKS = sampleBooks;

export const sampleImageSources: Record<string, string> = {
  'images/fog-lamp.svg': fogIllustration,
  'images/harbor.svg': harborIllustration,
  'images/mountain-bookshop.svg': svg('山中书铺', '合成插图', '#d8e5dd', '#9db9a9'),
  'images/repair-shop.svg': svg('雨天修理铺', '合成插图', '#ebd3c2', '#b7886f'),
  'images/south-platform.svg': svg('月台以南', '合成插图', '#e8dca8', '#b3a56b'),
};

export function getSampleImage(src: string): string | undefined {
  const key = src.replace(/^\.\//, '').replace(/\\/g, '/');
  return sampleImageSources[key];
}
