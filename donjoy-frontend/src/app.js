import './style.css';
import { icon, logo, emptyArt, art } from './art.js';
import { two, dayPlus, cnDate, clock, prettyDay, dayName, slotName, slotId, amount, inventory, existingOrder, stateOf, eligible, slot, order, escapeHtml as esc } from './store.js';
import { session, get, post, pages, pending, commit, intentKey } from './api.js';

const $=s=>document.querySelector(s);
const main=$('#main'),dialog=$('#modal');
let view='book',venue=null,date=dayPlus(1),pick=[],orders=[],page=0,filter='全部',search='',group='全部',toaster,busy=false;
let user=null,venues=[],slots=[],sports=[],near=false,afterLogin='',lastTick=Date.now(),issueAt=0;
const total=items=>items.reduce((n,i)=>n+i.price,0);
const nameFor={pending:'待支付',checking:'支付核对中',closed:'已关闭',booked:'已预约',using:'使用中',done:'已完成',refunding:'退款中',refunded:'已退款'};
const uid=()=>crypto.randomUUID();
const safeVenue=v=>({...v,name:esc(v.name),sport:esc(v.sport),area:esc(v.area),address:esc(v.address)});
function msg(t){
 clearTimeout(toaster);$('#toast').textContent=t;$('#toast').classList.add('on');
 toaster=setTimeout(()=>$('#toast').classList.remove('on'),2800);
}
function header(){
 $('#top').innerHTML=`<div class="wrap bar"><button class="logo" data-go="book">${logo}动享</button>
 <nav>${[['book','场地预订'],['find','发现场馆'],['orders','我的预约']].map(([id,t])=>`<button data-go="${id}" class="${view===id?'here':''}">${t}${id==='orders'&&user&&orders.some(o=>o.state==='pending')?'<i class="dot"></i>':''}</button>`).join('')}</nav>
 <div class="end"><span>${icon('pin',17)} 西安</span><button data-go="profile" class="person"><i>${user?esc(user.nickName?.slice(0,1)||'动'):icon('user')}</i><span>${user?esc(user.nickName||'我的账号'):'登录'}</span>${icon('down',15)}</button></div></div>`;
}
function book(){
 const v=safeVenue(venue);
 main.innerHTML=`<section class="hero s${v.sport}">
 ${art('main',v.sport)}<div class="intro"><div class="sport">${icon(v.sport==='羽毛球'?'shuttle':'court',16)}${v.sport}</div>
 <div class="name"><h1>${v.name}</h1><button data-go="find">${icon('change',15)}切换场馆</button></div>
 <div class="meta"><span>${icon('pin',16)}西安市${v.area}${v.address}</span><span>${icon('time',16)}08:00 – 22:00</span></div></div></section>
 <div class="layout"><section class="panel timetable"><div class="heading"><h2>选择日期</h2><button class="datepick" data-go="calendar">${icon('cal',17)}${date.slice(0,4)} 年 ${+date.slice(5,7)} 月 ${icon('down',14)}</button></div>
 <div class="days"><button aria-label="上一周" data-go="week" ${page?'':'disabled'}>${icon('left')}</button>
 ${Array.from({length:7},(_,i)=>{const n=i+page*7,d=dayPlus(n);return `<button class="day ${d===date?'chosen':''}" data-go="day" data-val="${d}"><span>${n===0?'今天':n===1?'明天':dayName(d)}</span><b>${d.slice(5).replace('-','/')}</b></button>`}).join('')}
 <button aria-label="下一周" data-go="week" ${page?'disabled':''}>${icon('right')}</button></div>
 <div class="heading slotsTitle"><h2>选择场地 <button class="link refresh" data-go="reload">刷新</button></h2><div class="legend"><span><i></i>可预订</span><span><i class="selected"></i>已选择</span><span><i class="sold"></i>不可订</span></div></div>
 <div class="gridScroll"><div id="matrix"></div></div>
 <div class="footnote">${icon('info',16)} 每格 1 小时 14 元，可跨场地多选<span class="scrollhint">，左右滑动查看更多</span></div>
 </section><aside class="panel" id="cart"></aside></div>`;
 paintGrid();
}

function paintGrid(){
 const times=Array.from({length:14},(_,i)=>8+i);
 const courts=[...new Set(slots.map(s=>s.court))];
 const cells=new Map(slots.map(s=>[s.court+'-'+s.h,s]));
 $('#matrix').innerHTML=courts.length?`<div class="line times"><span>场地</span><div class="axis">${[...times,22].map(h=>`<small>${two(h)}:00</small>`).join('')}</div></div>`+
 courts.map(court=>`<div class="line"><strong>${court} 号场</strong>${times.map(h=>{
  const s=cells.get(court+'-'+h),state=inventory(s,orders),sel=s&&pick.some(a=>a.id===s.id);
  const text={past:'已过时',sold:'不可订',mine:'我的预约',held:'待支付',returning:'退款中',free:'可订 14 元'}[state];
  const label=slotName({court,h})+' '+(sel?'已选择':text);
  return `<button class="slot ${state} ${sel?'selected':''}" data-go="slot" data-val="${s?.id||''}" title="${label}" aria-label="${label}" aria-pressed="${!!sel}" ${state==='free'?'':'disabled'}>${sel?icon('ok',19):({mine:'我的',held:'待付',returning:'退款'})[state]||''}</button>`;
 }).join('')}</div>`).join(''):'<p class="noSlots">当日暂无排期，请切换场馆或日期。</p>';
 cart();
}
function cart(){
 const n=pick.length;
 const lines=pick.map(s=>`<div class="item"><b>${s.court} 号场</b><span>${two(s.h)}:00–${two(s.h+1)}:00</span><b>${amount(s.price)}</b><button data-go="slot" data-val="${slotId(s)}" aria-label="移除 ${slotName(s)}">${icon('x',15)}</button></div>`).join('');
 $('#cart').innerHTML=`<div class="heading"><h2>${icon('ticket',22)}预订清单</h2>${n?'<button class="link" data-go="clear">清空</button>':'<span class="count">0 个时段</span>'}</div>
 ${n?`<div class="dateLine">${prettyDay(date)}　共 ${n} 小时</div><div class="items">${lines}</div>`:`<div class="empty">${emptyArt}<strong>暂未选择场地</strong><small>点击时段，将场地加入清单</small></div>`}
 <div class="total"><span>应付金额</span><strong><small>¥</small>${total(pick)/100}<small>.00</small></strong></div>
 <button class="primary full" data-go="checkout" ${n?'':'disabled'}>确认预订 ${icon('arrow')}</button>
 <div class="rules"><strong>${icon('shield',17)}预订须知</strong><p>每块场地每小时 14 元。下单后最多保留 5 分钟，请在开场前完成支付。</p><p>开场前至少 1 小时可全额退订，支持按时段单独退款。</p></div>`;
 $('#mobile').innerHTML=`<button data-go="cart"><b>¥${total(pick)/100}</b>　已选 ${n} 个时段 ${icon('down',14)}</button><button class="primary" data-go="checkout" ${n?'':'disabled'}>确认预订</button>`;
}

function render(){
 const scroll=$('.gridScroll')?.scrollLeft||0;
 header();main.className="wrap";$('#mobile').innerHTML='';
 if(view==='book'&&venue)book();else if(view==='find')finder();else if(view==='orders')historyList();
 else main.innerHTML='<div class="panel empty">暂无上架场馆</div>';
 if($('.gridScroll'))$('.gridScroll').scrollLeft=scroll;
 if(user&&pending(user.id))main.insertAdjacentHTML('afterbegin','<div class="notice">有操作待核对　<button class="link" data-go="check">查询结果</button></div>');
 main.insertAdjacentHTML('beforeend','<footer>动享运动　 /　 西安演示场馆 · 支付与退款为模拟操作</footer>');
}
function selectSlot(val){
 const s=slots.find(i=>slotId(i)===val),idx=pick.findIndex(i=>slotId(i)===val);
 if(idx>=0)pick.splice(idx,1);
 else if(s&&s.bookable)pick.push(s);
 else return msg('该时段不可预订');
 pick.sort((a,b)=>a.h-b.h||a.court-b.court);paintGrid();
}
function popup(title,body,buttons=''){
 dialog.innerHTML=`<div class="heading"><h2 id="modalTitle">${title}</h2><button data-go="dismiss" aria-label="关闭">${icon('x',22)}</button></div>
 ${body}<div class="actions">${buttons}</div>`;
 if(!dialog.open)dialog.showModal();
 dialog.scrollTop=0;
}
function btn(go,title,val='',primary=false){
 return `<button class="${primary?'primary':'outline'}" data-go="${go}" data-val="${val}">${title}</button>`;
}
function tabs(options,current,go){
 return `<div class="tabs">${options.map(k=>`<button data-go="${go}" data-val="${esc(k)}" aria-pressed="${k===current}">${esc(k)}</button>`).join('')}</div>`;
}

async function load(next=view,id=venue?.id,d=date){
 if(d<dayPlus(0))d=dayPlus(0);
 if(next==='orders'){
  orders=(await pages('/orders',50)).map(order);
 }else if(next==='find'||!id){
  const path=near?'/venues/nearby?longitude=108.831&latitude=34.13&radiusMeters=30000':'/venues';
  [venues,sports]=await Promise.all([pages(path),pages('/sports')]);
  if(!id)id=venues[0]?.id;
 }
 if(next==='book'&&id){
  const [detail,stock]=await Promise.all([get('/venues/'+id),pages('/venues/'+id+'/slots?date='+d)]);
  if(user && stock.some(s=>s.status==='BOOKED'||s.status==='HELD'||s.status==='REFUNDING')){
   orders=(await pages('/orders',50)).map(order);
  }
  venue=detail;slots=stock.map(slot);date=d;page=d>=dayPlus(7)?1:0;
  const before=pick.length;
  pick=slots.filter(s=>s.bookable&&pick.some(i=>i.id===s.id));
  if(before!==pick.length)msg('原选时段已不可订，请重新选择');
 }
 view=next;render();
}
async function moveTo(next){
 dialog.close();filter='全部';await load(next);window.scrollTo(0,0);
}
async function switchTo(id,d,force=false){
 const changed=id!==venue?.id||date!==d;
 if(changed&&pick.length&&!force){
  popup('切换'+(id!==venue?.id?'场馆':'日期')+'？','<p>切换后将清空当前已选的 '+pick.length+' 个时段。</p>',btn('dismiss','保留选择')+btn('switch','确认切换',id+'|'+d,true));return;
 }
 dialog.close();if(changed)pick=[];
 await load('book',id,d);window.scrollTo(0,0);
}
function finder(){
 main.innerHTML=`<div class="pageHead"><h1>发现场馆</h1><input id="query" type="search" aria-label="搜索场馆" placeholder="搜索场馆名称、区域或地址"></div>
 ${tabs(['全部',...sports.map(s=>s.name)],group,'sport')}<div class="nearby">${btn("near",near?"查看全部场馆":"西电南校区附近")}${near?"按距西电南校区的距离排序 · 30 公里内":""}</div><div id="venues"></div>`;
 $('#query').value=search;
 $('#query').oninput=e=>{search=e.target.value;showVenues()};
 showVenues();
}
function showVenues(){
 const list=venues.filter(v=>(group==='全部'||v.sport===group)&&(v.name+v.area+v.address+v.sport).includes(search.trim())).map(safeVenue);
 $('#venues').innerHTML=list.map(v=>`<article class="panel venue">
 <div class="hero s${v.sport}">${art('v'+v.id,v.sport)}<b>${v.sport}</b></div>
 <h2>${v.name}</h2><p>${icon('pin',15)} ${v.area}${v.address}${v.distanceMeters!=null?" · "+(v.distanceMeters/1000).toFixed(2)+" km":""}</p>
 <p>${icon('time',15)} 08:00 – 22:00　·　${v.courts} 块场地</p>
 <div class="heading"><b>¥14 / 小时</b>${btn('venue','选择场地',v.id,true)}</div></article>`).join('')||`<div class="empty panel">没有找到匹配的场馆${btn('reset','清除筛选')}</div>`;
}
function details(v,d,items,refund=false){
 return `<h3>${v.name}</h3><p>${prettyDay(d)}　·　${items.length} 个时段</p><div class="lines">${items.map(s=>{
 const can=eligible(s);
 return `<label class="detail">${refund?`<input type="checkbox" value="${slotId(s)}" data-price="${s.price}" ${can?'':'disabled'}>`:''}
 <span>${slotName(s)}<small>${s.refunded?'已退款':s.refunding?'退款处理中':s.status==='CANCELLED'?'订单已关闭':can?'最晚 '+two(s.h-1)+':00 退订':'已过退订截止时间'}</small></span>
 <b>${s.refunded?'已退 ':''}${amount(s.price)}</b></label>`;
 }).join('')}</div>`;
}
function remaining(until){
 const sec=Math.max(0,Math.ceil((until-Date.now())/1000));return two(Math.floor(sec/60))+':'+two(sec%60);
}
const timer=o=>`<b data-until="${o.until}">${remaining(o.until)}</b>`;
function orderButtons(o){
 if(stateOf(o)==='pending')return btn('cancel','取消订单',o.id)+btn('pay','继续支付',o.id,true);
 if(o.state==='paid'&&o.items.some(s=>eligible(s)))return btn('refund','退订退款',o.id);
 return '';
}
function historyList(){
 const rows=orders.filter(o=>filter==='全部'||(filter==='待支付'&&o.state==='pending')||nameFor[stateOf(o)]===filter||(filter==='已退款'&&o.items.some(s=>s.refunded)));
 main.innerHTML=`<div class="pageHead"><h1>我的预约 <button class="link refresh" data-go="reload">刷新</button></h1>${btn('book','去订场',0,true)}</div>
 ${tabs(['全部','待支付','已预约','使用中','已完成','退款中','已退款','已关闭'],filter,'filter')}
 <div class="history">${rows.map(o=>{
 const status=stateOf(o),back=o.refundedCents;
 return `<article class="panel order"><div class="heading"><small>订单号　${o.id}</small><b class="status ${status}">${nameFor[status]}</b></div>
 <h2>${esc(o.venueName)}</h2><p>${prettyDay(o.date)}　·　${o.items.length} 个时段</p>
 <div class="chips">${o.items.map(s=>`<span class="${s.refunded?'returned':''}">${slotName(s)}${s.refunded?' 已退':s.refunding?' 退款中':''}</span>`).join('')}</div>
 <div class="heading bottom"><div>${status==='checking'?'超时核对中 ':o.state==='pending'?'剩余 '+timer(o)+'　待付':o.state==='closed'?'未扣款 ':'实付 '}${o.state==='closed'?'':`<strong>${amount(o.total)}</strong>`}
 ${back?' · 已退 '+amount(back):''}</div>
 <div class="actions"><button class="link" data-go="detail" data-val="${o.id}">订单详情</button>${orderButtons(o)}</div></div></article>`;
 }).join('')||`<div class="panel empty">${emptyArt}<strong>${filter==='全部'?'还没有预约':'暂无'+filter+'的订单'}</strong>${btn('book','选择场地')}</div>`}</div>`;
}
function openOrder(go,o){
 const id=o.id,v={name:esc(o.venueName)},summary=details(v,o.date,o.items);
 if(go==='pay'&&stateOf(o)==='pending'){
  popup('支付订单',`<div class="notice">请在 ${timer(o)} 内支付，超时后由系统核对支付状态。</div>${summary}<p>本地演示，不会实际扣款。</p>`,btn('dismiss','稍后支付')+btn('paid','模拟支付 '+amount(o.total),id,true));
 }else if(go==='cancel'&&o.state==='pending'){
  popup('取消待支付订单？','<p>取消后将释放所有待支付时段。</p>',btn('dismiss','返回')+btn('void','取消订单',id,true));
 }else if(go==='refund'&&o.items.some(s=>eligible(s))){
  popup('选择退订时段',`<p>开场前至少 1 小时可全额退款。退款成功后释放选中的场地，其他时段保留。</p>${details(v,o.date,o.items,true)}`,btn('dismiss','返回')+btn('back','确认模拟退款',id,true));
  updateRefund();
 }else{
  popup('订单详情 · '+nameFor[stateOf(o)],summary+`<p>订单号　${id}<br>下单时间　${cnDate(o.created)} ${clock(o.created)}<br>订单总额　${amount(o.total)}<br>${o.state==='paid'?'已退金额　'+amount(o.refundedCents):o.state==='closed'?'未扣款':'支付剩余 '+timer(o)}</p>`,orderButtons(o));
 }
}
function refundItems(){
 return Array.from(dialog.querySelectorAll('input:checked'),x=>Number(x.value));
}
function updateRefund(){
 const ids=refundItems(),b=dialog.querySelector('[data-go="back"]');
 if(!b)return;
 const sum=Array.from(dialog.querySelectorAll('input:checked'),x=>Number(x.dataset.price)).reduce((a,b)=>a+b,0);
 b.disabled=!ids.length;b.textContent='确认模拟退款 '+amount(sum);
}
dialog.onchange=updateRefund;
dialog.addEventListener('click',e=>{if(e.target===dialog&&e.target.closest('dialog')&&!busy){
 const r=dialog.getBoundingClientRect();if(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)dialog.close();
}});

dialog.addEventListener('cancel',e=>{if(busy)e.preventDefault()});
let demoLogin=false;
function profile(reason=''){
 if(user){
  popup(esc(user.nickName||'我的账号'),'<p>注册信息和订单由动享后端保存。</p>',btn('logout','退出账号')+btn('orders','我的预约','',true));
  return;
 }
 popup('登录动享',`<form id="login-form">
 <p id="feedback" role="status">${esc(reason||'登录后可提交预订、查看订单和退订。')}</p>
 <label>手机号<input id="phone" type="tel" inputmode="numeric" maxlength="11" autocomplete="tel" placeholder="请输入 11 位手机号" required></label>
 <label>验证码<div class="code-row"><input id="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" placeholder="6 位数字" required>
 <button type="button" class="link" data-go="send">获取验证码</button></div></label>
 <button class="primary full" type="submit">登录</button>
 <p>开发环境使用 Redis 模拟短信收件箱，不发送真实短信。</p></form>
 ${demoLogin&&['127.0.0.1','localhost'].includes(location.hostname)?'<div class="demo"><button class="outline full" data-go="demo">使用本机体验账号</button><p>本机共用的演示账号，订单对该账号的使用者可见。</p></div>':''}`);
 $('#login-form').onsubmit=e=>{e.preventDefault();run('login')};
 updateSend();
}
function updateSend(){
 const b=$('[data-go="send"]');if(!b)return;
 const left=Math.ceil((issueAt-Date.now())/1000);
 b.disabled=left>0;b.textContent=left>0?left+' 秒后重发':'获取验证码';
}
function resetAuth(){
 session.token=null;user=null;orders=[];filter='全部';dialog.close();
 if(view==='orders'){main.innerHTML='<div class="panel empty">登录后查看预约</div>'}
 else if(view==='book'&&$('#matrix'))paintGrid();
 header();
}
async function login(demo){
 if(!demo && !/^1[3-9]\d{9}$/.test($('#phone').value))throw Error('请输入正确的手机号');
 if(!demo && !/^\d{6}$/.test($('#code').value))throw Error('请输入 6 位验证码');
 session.token=demo?await post('/user/local-demo'):await post('/user/login',{phone:$('#phone').value,code:$('#code').value});
 user=await get('/user/me');dialog.close();header();
 const go=afterLogin;afterLogin='';
 if(pending(user.id)){await load('orders');return unresolved()}
 if(go==='orders'||view==='orders')return moveTo('orders');
 await load();
 if(go==='checkout'&&pick.length)await act('checkout');
 else msg('登录成功');
}
function unresolved(){
 const saved=pending(user.id);if(!saved)return;
 const creating=saved.path==='/orders';
 popup('操作结果待核对',`<p>请求未收到明确回执，请先核对结果，避免重复预订。</p>
 <p>${creating?'下单请求号　'+esc(saved.body.requestId):'订单号　'+esc(saved.path.split('/')[2])}</p>`,
 btn('lookup','查询结果')+btn('retry','按原请求重试','',true));
}
async function lookup(){
 const saved=pending(user.id);
 if(!saved)return moveTo('orders');
 const create=saved.path==='/orders';
 const path=create?'/orders/by-request/'+saved.body.requestId:'/orders/'+saved.path.split('/')[2];
 let result;
 try{result=order(await get(path))}
 catch(err){if(err.status===404)return popup('暂未查到订单','<p>可按原请求号重试，或稍后再查。</p>',btn('lookup','再次查询')+btn('retry','按原请求重试','',true));throw err}
 const matched=create||(saved.path.endsWith('/refunds')?
  saved.body.reservationIds.every(i=>result.items.some(s=>s.id===i&&(s.refunding||s.refunded))):result.state!=='pending');
 if(!matched)return popup('尚未确认操作',details({name:esc(result.venueName)},result.date,result.items),
  btn('lookup','再次查询')+btn('retry','按原请求重试','',true));
 sessionStorage.removeItem(intentKey(user.id));if(create)pick=[];
 await moveTo('orders');openOrder(create?'pay':'detail',result);
}
async function apply(intent){
 const result=await commit(user.id,intent);
 dialog.close();filter='全部';
 if(intent.path==='/orders'){
  pick=[];const o=order(result);
  await moveTo('orders');return openOrder('pay',o);
 }
 if(intent.path.endsWith('/cancel')){
  await moveTo('orders');return msg('订单已关闭，场地已释放');
 }
 const paid=intent.path.endsWith('/mock-pay');
 let success=paid?result.status==='PAID':result.status==='SUCCEEDED';
 if(!paid){
  popup('退款申请已受理','<p>正在核对退款结果。退款成功前，所选场次仍保留占位。</p>');
  for(let i=0;!success&&i<5;i++){
   await new Promise(r=>setTimeout(r,850));
   const check=await get(intent.path+'/'+result.id);
   success=check.status==='SUCCEEDED';
  }
 }
 await moveTo('orders');
 if(!success)return msg(paid?'订单状态已更新，请查看详情':'退款处理中，请稍后查看订单');
 popup(paid?'预约成功':'退款成功',`<div class="success">${icon('ok',32)}</div><div class="result">模拟${paid?'支付':'退款'} ${amount(paid?result.totalCents:result.amountCents)}</div>
 <p class="center">${paid?'场地已锁定，可在「我的预约」查看或退订。':'已退时段重新开放，其他时段不受影响。'}</p>`,btn('book','继续订场')+btn('orders','查看预约','',true));
}
async function act(go,val){
 if(go==='dismiss')return dialog.close();
 if(go==='init'){
  header();main.innerHTML='<div class="panel empty">正在加载场馆…</div>';
  demoLogin=await get('/user/options').then(options=>options.demoLogin===true).catch(()=>false);
  if(session.token){
   try{user=await get('/user/me')}catch(error){if(error.status!==401)throw error;resetAuth();msg('登录已失效，请重新登录')}
  }
  await load('book');
  if(user&&pending(user.id))unresolved();
  return;
 }
 if(go==='profile'){afterLogin='';return profile()}
 if(!user&&['orders','checkout'].includes(go)){afterLogin=go;return profile()}
 if(go==='send'){
  const phone=$('#phone').value;
  if(!/^1[3-9]\d{9}$/.test(phone))throw Error('请输入正确的手机号');
  await post('/user/code?phone='+phone);
  issueAt=Date.now()+60000;updateSend();$('#feedback').textContent='验证码已发往开发环境收件箱，2 分钟内有效';$('#code').focus();return;
 }
 if(go==='demo'||go==='login')return login(go==='demo');
 if(go==='logout'){
  await post('/user/logout');pick=[];resetAuth();await moveTo('book');return msg('已退出账号');
 }
 if(go==='reload')return load();
 if(go==='slot')return selectSlot(val);
 if(go==='clear'){pick=[];return paintGrid()}
 if(go==='near'){near=!near;return load('find')}
 if(go==='day'||go==='week')return switchTo(venue.id,go==='day'?val:dayPlus(page?0:7));
 if(go==='retry')return apply(pending(user.id));
 if(go==='lookup')return lookup();
 if(go==='check')return unresolved();
 if(user&&pending(user.id)&&['submit','paid','void','back','checkout'].includes(go))return unresolved();
 if(['book','find','orders'].includes(go)){filter='全部';return moveTo(go)}
  if(go==='cart')return $('#cart').scrollIntoView({behavior:'smooth'});
  if(go==='calendar')return popup('选择日期',`<div class="calendar">${Array.from({length:14},(_,i)=>{
   const d=dayPlus(i);return `<button class="day ${date===d?'chosen':''}" data-go="day" data-val="${d}"><span>${dayName(d)}</span>${d.slice(5).replace('-','/')}</button>`;
  }).join('')}</div>`);
  if(go==='switch'){const [id,d]=val.split('|');return switchTo(+id,d,true)}
  if(go==='venue')return switchTo(+val,date);
  if(go==='sport'||go==='reset'){group=val||'全部';if(go==='reset')search='';return render()}
  if(go==='filter'){filter=val;return render()}
  if(go==='checkout'&&pick.length)return popup('确认预订',details(safeVenue(venue),date,pick)+
   '<p>下单后最多保留 5 分钟，最晚需在开场前支付。支付成功后锁场，开场前至少 1 小时可全额退订。</p>',
   btn('dismiss','继续选场')+btn('submit','提交订单 '+amount(total(pick)),'',true));

 if(go==='submit')return apply({path:'/orders',body:{requestId:uid(),slotIds:pick.map(s=>s.id)}});
 if(['pay','refund','detail','cancel'].includes(go)){
  return openOrder(go,order(await get('/orders/'+val)));
 }
 if(go==='void'||go==='paid')return apply({path:'/orders/'+val+(go==='paid'?'/mock-pay':'/cancel'),body:{}});
 if(go==='back')return apply({path:'/orders/'+val+'/refunds',body:{requestId:uid(),reservationIds:refundItems()}});
}
async function run(go,val){
 if(busy)return;
 busy=true;document.body.setAttribute('aria-busy','true');
 try{await act(go,val)}
 catch(error){
  if(error.status===401){
   resetAuth();afterLogin=go==='orders'||view==='orders'?'orders':'';return profile(error.message);
  }
  if(dialog.open&&$('#feedback')){
   $('#feedback').textContent=go==='demo'&&error.status===404?'未开启本机体验，请使用手机号登录':error.message;return;
  }
  dialog.close();
  if(user&&pending(user.id)){if(venue||view!=='book')render();return unresolved()}
  if(go==='init'||!venue&&view==='book'){
   main.innerHTML=`<div class="panel empty"><strong>${esc(error.message)}</strong>${btn('init','重新加载')}${btn('find','发现场馆')}</div>`;return;
  }
  if(error.status===409||error.status===404||['submit','paid','void','back'].includes(go)){
   const selected=pick.map(s=>s.id);
   try{
    await load();
    if(user&&error.code==='SLOT_UNAVAILABLE'){
     const own=existingOrder(selected.filter(id=>slots.some(s=>s.id===id&&!s.bookable)),orders);
     if(own)return popup('已有预约记录','<p>你选择的时段中有场次已在自己的订单里。请先查看原订单，无需再次提交。</p>',
        btn('dismiss','重新选场')+btn('orders','查看我的预约','',true));
    }
   }catch(refreshError){
    if(refreshError.status===401){resetAuth();return profile(refreshError.message)}
   }
  }
  const tips={SLOT_UNAVAILABLE:'所选时段已不可订，可能已被预约或临时关闭。请重新选场。',
   REQUEST_CONFLICT:'请求号已用于其他时段，请先查看我的预约。',REFUND_TOO_LATE:'距开场不足一小时，已超过退订截止时间。',
   NOT_REFUNDABLE:'该时段已退款或正在处理，请查看最新订单。'};
  msg((tips[error.code]||error.message)+(error.requestId?' · 请求号 '+error.requestId.slice(0,8):''));
 }finally{busy=false;document.body.removeAttribute('aria-busy')}
}
document.addEventListener('click',e=>{
 const b=e.target.closest('[data-go]');
 if(b&&!b.disabled)run(b.dataset.go,b.dataset.val);
});
setInterval(()=>{
 if(busy)return;
 updateSend();
 document.querySelectorAll('[data-until]').forEach(el=>el.textContent=remaining(+el.dataset.until));
 const now=Date.now();
 if(dialog.open){
  const deadline=dialog.querySelector('[data-until]');
  if(deadline&&Number(deadline.dataset.until)<=now){
   dialog.close();msg('支付时间已到，正在核对订单');run('reload');
  }
  return;
 }
 if(document.hidden||now-lastTick<4000)return;
 const moving=view==='orders'&&orders.some(o=>['checking','refunding'].includes(stateOf(o)));
 if(moving||view==='orders'&&now-lastTick>=30000||view==='book'&&now-lastTick>=20000&&$('#matrix')){
  lastTick=now;run('reload');
 }
},1000);
run('init');
