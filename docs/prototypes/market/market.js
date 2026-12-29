const $ = selector => document.querySelector(selector)
const paths = {
  shield:'M12 2 4 5v6q0 7 8 11 8-4 8-11V5z M8.5 11l2.4 2.5L16 8.5',
  cart:'M2 3h3l2.6 12a2 2 0 0 0 2 1.6h8a2 2 0 0 0 2-1.6L22 7H6 M11 20a1 1 0 1 1-2 0 1 1 0 1 1 2 0 M19 20a1 1 0 1 1-2 0 1 1 0 1 1 2 0',
  search:'M17.5 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 0 1 15 0 M16 16l5 5',
  history:'M3 4v5h5 M3 9a9.3 9.3 0 1 1 .7 8 M12 7v5l4 2',
  menu:'M3 5h18 M3 12h18 M3 19h18',
  home:'M4 10V6q0-2 2-2h12q2 0 2 2v4 M6 14v-2a2 2 0 0 0-4 0v5q0 2 2 2h16q2 0 2-2v-5a2 2 0 0 0-4 0v2H6 M5 19v2m14-2v2',
  headphones:'M3 15v-4a9 9 0 0 1 18 0v4 M3 13h5v8H6q-3 0-3-3z M21 13h-5v8h2q3 0 3-3z',
  cup:'M3 8h14v6a6 6 0 0 1-6 6H9a6 6 0 0 1-6-6z M17 9h2a3 3 0 0 1 0 6h-2 M6 2v3m4-3v3m4-3v3',
  bag:'M4 7h16l1 14H3z M8 10V6a4 4 0 1 1 8 0v4',
  lamp:'M7 3h10l4 10H3z M12 13v8M6 21h12 M17 13v4',
  bath:'M3 15h16q2 0 2 3t-2 3H5q-3 0-3-3t3-3 M19 15H5q-3 0-3-3t3-3h14q3 0 3 3t-3 3 M6 9a3 3 0 0 1 0-6h11a3 3 0 0 1 0 6 M6 6h3v6l2-1.5 2 1.5V6h4',
  wallet:'M3 8q0-2 2-2h14q2 0 2 2v11H5q-2 0-2-2V6q0-2 2-2l11-2v4 M21 11h-5v4h5',
  box:'M3 7l9-5 9 5v10l-9 5-9-5z M3 7l9 5 9-5 M12 12v10 M8 4.5l9 5v4',
  truck:'M2 17V5h13v12H8 M15 9h4l3 4v4h-2 M8 18a2 2 0 1 1-4 0 2 2 0 1 1 4 0 M20 18a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  smile:'M7.5 7v3m9-3v3 M5 14q7 9 14 0',
  next:'M9 5l7 7-7 7',arrow:'M3 12h17m-6-6 6 6-6 6',
  sort:'M8 4v16m-4-12 4-4 4 4m4-4v16m-4-4 4 4 4-4',
  down:'M12 4v16m-6-6 6 6 6-6',up:'M12 20V4m-6 6 6-6 6 6',close:'M5 5l14 14M5 19 19 5'
}
function icon(key) {
  return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${paths[key]}"/></svg>`
}
document.querySelectorAll('[data-icon]').forEach(el => el.innerHTML = icon(el.dataset.icon))

const compact = new URLSearchParams(location.search).has('demo')
$('#mode').href = compact ? 'index.html' : '?demo=2'
$('#mode').textContent = compact ? '查看完整示例目录' : '查看仅有两件商品的布局'
const categories = [
  ['home','家居收纳'], ['headphones','数码影音'], ['cup','餐厨水具'],
  ['bag','服饰鞋包'], ['lamp','灯饰照明'], ['bath','家纺洗护']
]
// 数字图片编号对应 collection.png 下半部从左至右的两行商品。
const items = [
  [0,'奶油蘑菇台灯',4,159,'柔光调节，床头阅读','暖白色',326],
  [1,'无线降噪耳机',1,399,'头戴式，轻盈包耳','曜石黑',582],
  [2,'不锈钢随行杯',2,89,'真空保温，随手便携','鼠尾草绿 / 380ml',261],
  [3,'帆布通勤托特包',3,139,'加厚帆布，宽底大容量','原色帆布',192],
  ['basket','棉麻收纳篮',0,129,'柔韧编织，衣物杂物分类收纳','自然色 / 标准款',223],
  [4,'橡木休闲椅',0,899,'实木扶手，细纹软包','苔藓绿',171],
  [5,'轻便复古休闲鞋',3,269,'透气鞋面，缓震鞋底','米白 / 38 码|米白 / 39 码',132],
  [6,'便携数码相机',1,1699,'金属机身，轻巧随拍','银色',79],
  [7,'纯棉浴巾三件套',5,99,'蓬松吸水，亲肤长绒棉','大地色系',157],
  ['cable','桌面充电线',1,60,'短线设计，减少桌面线材缠绕','黑色 / USB-C',73]
].map(([image,name,cat,price,desc,spec,sales],id) => ({
  image,name,cat,price,desc,specs:spec.split('|'),sales,id,
  code:id===4?'PRODUCT-1':id===9?'PRODUCT-2':'CY-00'+(id+1)
}))
const catalog = compact ? [items[4],items[9]] : items
const ranking = [...catalog].sort((a,b)=>b.sales-a.sales)
const slides = compact ? [
  [4,'本周精选','收好零碎，<br>留出空间。'],[9,'桌面好物','桌面清爽，<br>随手充电。']
] : [
  [5,'本周精选','把家，住成<br>喜欢的样子。'],[1,'数码精选','戴上耳机，<br>听见细节。'],[2,'出行好物','一杯温度，<br>随身带走。']
]
function photo(p) {
  if (typeof p.image==='string') return `<span class="photo ${p.image}"></span>`
  const x = (p.image%4*100.75+.375)/3.03
  const y = (Math.floor(p.image/4+2)*100.75+.375)/3.03
  return `<span class="photo" style="--x:${x}%;--y:${y}%"></span>`
}
const price = value => `<b class="money"><span>¥</span>${value.toFixed(2)}</b>`
function slide(n) {
  const [id,label,title] = slides[n]
  $('#backdrop').className = id===5?'':'alt'
  $('#backdrop').innerHTML = id===5?'':photo(items[id])
  $('#topic').textContent = label
  $('h1').innerHTML = title
  $('#visit').onclick = ()=>detail(id)
  $('#dots').innerHTML = slides.map(([id,label],i)=>`<button aria-label="${label}" data-slide="${i}" aria-pressed="${i===n}"></button>`).join('')
}
const catButtons = categories.map(([key,label],i)=>catalog.some(p=>p.cat===i)
  ? `<button class="category" data-cat="${i}">${icon(key)}${label}${icon('next')}</button>`:'').join('')
$('#categories').innerHTML = catButtons
$('#leaders').innerHTML = ranking.slice(0,2).map((p,i)=>`<button data-id="${p.id}"><strong>${i+1}</strong>${photo(p)}<span>${p.name}<b>¥${p.price}</b></span></button>`).join('')
if (compact) {
  document.body.classList.add('compact')
  $('.menu [data-nav="新品上架"]').outerHTML='<button data-cat="0">家居收纳</button>'
  $('.menu [data-nav="热销排行"]').outerHTML='<button data-cat="1">数码影音</button>'
  $('.menu [data-nav="百元好物"]').remove()
  $('.rank').outerHTML=`<div class="links">
    <button data-panel="address">收货地址${icon('next')}</button>
    <button data-panel="history">浏览记录${icon('next')}</button>
    <button data-panel="help">配送与售后${icon('next')}</button></div>`
}

let scope='首页',sort='综合',ascending=true,keyword=''
function render() {
  let list = [...catalog]
  let title = scope
  if (scope==='首页') title='精选好物'
  if (scope==='新品上架') list=list.filter(p=>[0,3,6,9].includes(p.id))
  if (scope==='百元好物') list=list.filter(p=>p.price<=100)
  if (scope==='热销排行') list=[...ranking]
  if (typeof scope==='number') {
    title=categories[scope][1]
    list=list.filter(p=>p.cat===scope)
  }
  if (keyword) {
    title='“'+keyword+'” 的搜索结果'
    list=list.filter(p=>[p.name,p.code,p.desc,categories[p.cat][1],...p.specs].join(' ').toLowerCase().includes(keyword.toLowerCase()))
  }
  if (sort==='销量') list.sort((a,b)=>b.sales-a.sales)
  if (sort==='价格') list.sort((a,b)=>(a.price-b.price)*(ascending?1:-1))
  $('#heading').textContent=title
  $('#reset').hidden=scope==='首页'&&!keyword
  document.querySelectorAll('[data-nav]').forEach(b=>b.setAttribute('aria-current',b.dataset.nav===scope&&!keyword))
  document.querySelectorAll('[data-cat]').forEach(b=>b.setAttribute('aria-pressed',+b.dataset.cat===scope))
  document.querySelectorAll('[data-sort]').forEach(b=>b.setAttribute('aria-pressed',b.dataset.sort===sort))
  $('[data-sort="价格"] i').innerHTML=icon(sort!=='价格'?'sort':ascending?'up':'down')
  $('#products').className=list.length<=2?'few':''
  $('#products').innerHTML=list.map(p=>`
    <article class="card surface">${photo(p)}
      <div class="info">
        <button class="name" data-id="${p.id}">${p.name}</button>
        <small>${p.desc}</small>
        <div class="price">${price(p.price)}
          <button class="add" aria-label="${p.name}选择规格" data-id="${p.id}">${icon('cart')}</button>
        </div>
      </div>
    </article>`).join('')||'<div class="empty">没有找到相关商品<button class="pill dark" data-nav="首页">查看全部商品</button></div>'
}
function filter(next,query=''){
  $('dialog').close()
  scope=next
  keyword=query
  $('#query').value=query
  sort=next==='热销排行'?'销量':'综合'
  render()
  if(scope==='首页'&&!keyword) window.scrollTo(0,0)
  else $('#shelf').scrollIntoView()
}
$('form').onsubmit=e=>{ e.preventDefault();filter('首页',$('#query').value.trim()) }
$('#reset').onclick=()=>filter('首页')

const dialog=$('dialog')
function openPanel(title,content) {
  $('#title').textContent=title
  $('#body').innerHTML=content
  if(!dialog.open) dialog.showModal()
  dialog.scrollTop=0
}
$('#close').onclick=()=>dialog.close()
dialog.onclick=e=>{
  const r=dialog.getBoundingClientRect()
  if(e.target===dialog&&(e.clientX<r.left||e.clientX>r.right||e.clientY<r.top||e.clientY>r.bottom)) dialog.close()
}
const viewed=new Set()
const cart=[{id:4,spec:0,qty:1,selected:true},{id:9,spec:0,qty:1,selected:true}]
function updateCount(){
  $('#count').textContent=cart.reduce((sum,line)=>sum+line.qty,0)
}
function step(qty) {
  return `<div class="step"><button data-delta="-1" aria-label="减少数量" ${qty<=1?'disabled':''}>−</button><output>${qty}</output><button data-delta="1" aria-label="增加数量" ${qty>=99?'disabled':''}>+</button></div>`
}
function detail(id) {
  const p=items[id]
  viewed.delete(id)
  viewed.add(id)
  let qty=1,spec=0
  openPanel('商品详情',`<div class="row">${photo(p)}<div><h3>${p.name}</h3><small>${p.desc}</small>${price(p.price)}</div></div>
    <small>商品编码　${p.code}　 ·　全站免运费</small>
    <div class="specs">${p.specs.map((label,i)=>`<button data-spec="${i}" aria-pressed="${i===0}">${label}</button>`).join('')}</div>
    <div class="summary">购买数量 <div id="qty">${step(1)}</div></div>
    <button class="pill dark" id="add">加入购物车</button>`)
  function refresh() {
    const line=cart.find(l=>l.id===id&&l.spec===spec)
    const full=qty+(line?.qty||0)>99
    $('#add').disabled=full
    $('#add').textContent=full?'同一规格最多购买 99 件':'加入购物车'
  }
  document.querySelectorAll('[data-spec]').forEach(b=>b.onclick=()=>{
    spec=+b.dataset.spec
    document.querySelectorAll('[data-spec]').forEach(el=>el.setAttribute('aria-pressed',el===b))
    refresh()
  })
  $('#qty').onclick=e=>{
    const b=e.target.closest('[data-delta]')
    if(!b)return
    qty+=+b.dataset.delta
    $('#qty').innerHTML=step(qty)
    refresh()
  }
  $('#add').onclick=()=>{
    let line=cart.find(l=>l.id===id&&l.spec===spec)
    if (!line) {
      line={id,spec,qty:0}
      cart.push(line)
    }
    line.qty+=qty
    line.selected=true
    updateCount()
    viewCart()
  }
  refresh()
}
const address='小橙　138 **** 2368<br>杭州市西湖区文一路 88 号'
function viewCart(checkout=false) {
  const lines=cart.filter(l=>l.selected)
  const total=lines.reduce((sum,l)=>sum+l.qty*items[l.id].price,0)
  if (!cart.length) return openPanel('购物车','<div class="empty">购物车还是空的<button class="pill dark" data-nav="首页">去逛逛</button></div>')
  const rows=cart.map((l,i)=>{
    if(checkout&&!l.selected)return ''
    const p=items[l.id]
    return `<div class="row" data-line="${i}">
      ${checkout?'':`<input type="checkbox" aria-label="选中${p.name}" ${l.selected?'checked':''}>`}
      ${photo(p)}<div><strong>${p.name}</strong><small>${p.specs[l.spec]}</small>${price(p.price)}</div>
      ${checkout?'× '+l.qty:step(l.qty)+'<button class="muted" data-remove>移除</button>'}
    </div>`
  }).join('')
  openPanel(checkout?'结算预览':'购物车', (checkout?'<p>'+address+'</p>':'')+rows+
    `<div class="summary"><span>合计　${price(total)}</span><button class="dark pill" id="next" ${!lines.length?'disabled':''}>${checkout?'返回购物车':'去结算'}</button></div>
    <small>${checkout?'免运费，原型仅预览，不会提交订单。':'已选 '+lines.reduce((n,l)=>n+l.qty,0)+' 件商品，免运费'}</small>`)
  $('#next').onclick=()=>viewCart(!checkout)
  document.querySelectorAll('[data-line]').forEach(row=>{
    const i=+row.dataset.line
    row.onclick=e=>{
      const el=e.target
      if(el.matches('input')) cart[i].selected=el.checked
      else if(el.matches('[data-delta]')) cart[i].qty+=+el.dataset.delta
      else if(el.matches('[data-remove]')) cart.splice(i,1)
      else return
      updateCount()
      viewCart()
    }
  })
}
const orders=[['待付款','wallet',compact?9:1],['待发货','box',4],['待收货','truck',compact?null:2]]
$('#orders').innerHTML=orders.map(([label,key,id])=>`<button data-orders="${label}">${icon(key)}${id===null?'':'<b>1</b>'}${label}</button>`).join('')
function showOrders(status) {
  const rows=orders.filter(([key,,id])=>id!==null&&(status==='全部'||key===status)).map(([key,,id])=>
    `<div class="row">${photo(items[id])}<div>${items[id].name}<strong>¥${items[id].price}</strong></div>${key}</div>`)
  openPanel('我的订单',`<div class="specs">${['全部',...orders.map(o=>o[0])].map(key=>`<button data-orders="${key}" aria-pressed="${status===key}">${key}</button>`).join('')}</div>`+(rows.join('')||'<p>暂无相关订单</p>'))
}
const panels={
  account:()=>openPanel('个人中心','<h3>你好，小橙</h3><button class="pill dark" data-orders="全部">我的订单</button><button data-panel="address">收货地址</button><button data-panel="history">浏览记录</button>'),
  address:()=>openPanel('收货地址','<p>'+address+'</p>'),
  help:()=>openPanel('帮助中心','<h3>配送与售后</h3><p>全站免运费。未发货订单可申请整单退款，已发货与已完成订单无法自助退款。</p><button class="pill dark" data-orders="全部">查看我的订单</button>'),
  cart:()=>viewCart(),
  history:()=>openPanel('浏览记录',[...viewed].reverse().map(id=>`<button class="row" data-id="${id}">${photo(items[id])}${items[id].name} ${price(items[id].price)}</button>`).join('')||'<p>暂时还没有浏览过商品。</p>')
}
$('#all').onclick=()=>openPanel('全部商品分类','<button class="pill dark" data-nav="首页">查看全部商品</button>'+catButtons)
document.addEventListener('click',e=>{
  const b=e.target.closest('button')
  if(!b)return
  const d=b.dataset
  if(d.nav) filter(d.nav)
  if(d.cat) filter(+d.cat)
  if(d.slide) slide(+d.slide)
  if(d.panel) panels[d.panel]()
  if(d.orders) showOrders(d.orders)
  if(d.id) detail(+d.id)
  if(d.sort) {
    ascending=sort!=='价格'||!ascending
    sort=d.sort
    render()
  }
})
slide(0)
updateCount()
render()

