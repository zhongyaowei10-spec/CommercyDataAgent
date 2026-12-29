const $=s=>document.querySelector(s),esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const entries=[
['支付金额统计口径','指标口径','支付金额','paidAmount','按支付成功事件时间统计订单明细金额，退款单独核算。',true],
['净支付金额统计口径','指标口径','净支付金额','netPaidAmount','支付金额减去退款金额，按成功事件发生时间统计。',true],
['成交额的业务含义','业务别名','支付金额','paidAmount','成交额、实收金额对应支付金额指标。',true],
['退款金额统计口径','指标口径','退款金额','refundAmount','按退款成功时间汇总退款金额。',true],
['查询本周销售额','问法库','支付金额','paidAmount','本周的支付金额是多少？按天展示。',true],
['按品类分析净收入','问法库','净支付金额','netPaidAmount','本月各品类净支付金额分别是多少？',true],
['订单明细金额字段说明','数据库字段口径','明细金额','LINE_AMOUNT','订单商品明细对应的成交金额，用于支付与退款事件汇总。',true],
['旧版销售别名说明','业务别名','支付金额','paidAmount','历史销售额表述，待统一为支付金额。',false]
].map((r,i)=>({id:i+1,title:r[0],type:r[1],target:r[2],code:r[3],body:r[4],enabled:r[5]}));
const rules=[['支付金额','paidAmount','基础聚合','支付成功 / 明细金额 / 求和'],['退款金额','refundAmount','基础聚合','退款成功 / 明细金额 / 求和'],['净支付金额','netPaidAmount','指标相减','支付金额 − 退款金额'],['支付订单数','paidOrderCount','基础聚合','支付成功 / 订单标识 / 去重计数'],['客单价','averageOrderValue','指标比率','支付金额 ÷ 支付订单数']];
let tab='entries',dialogKind='',editing=null;
function toast(t){$('#toast').textContent=t;$('#toast').style.display='block';setTimeout(()=>$('#toast').style.display='none',2500)}
function render(){
const heads=tab==='entries'?['知识标题 / 正文摘要','知识类型','关联目标','索引状态','操作']:tab==='rules'?['指标名称 / 标识','计算方式','计算规则','统计维度','操作']:['草稿 / 候选版本','来源','构建状态','索引条目','操作'];
$('#thead').innerHTML='<tr>'+heads.map(h=>'<th>'+h+'</th>').join('')+'</tr>';
let rows=entries.filter(e=>(!$('#keyword').value||(e.title+e.body+e.code).includes($('#keyword').value))&&(!$('#type').value||e.type===$('#type').value)&&(!$('#status').value||e.enabled===($('#status').value==='纳入索引')));
if(tab==='entries')$('#tbody').innerHTML=rows.map(e=>'<tr><td class="entry-title"><strong>'+esc(e.title)+'</strong><small>'+esc(e.body)+'</small></td><td><span class="kind">'+e.type+'</span></td><td>'+e.target+'<small>'+e.code+'</small></td><td><span class="badge '+(!e.enabled?'off':'')+'">'+(e.enabled?'纳入索引':'不纳入索引')+'</span></td><td><button class="action" data-view="'+e.id+'">查看</button><button class="action" data-edit="'+e.id+'">编辑</button></td></tr>').join('');
if(tab==='rules')$('#tbody').innerHTML=rules.map((r,i)=>'<tr><td><strong>'+r[0]+'</strong><small>'+r[1]+'</small></td><td>'+r[2]+'</td><td>'+r[3]+'</td><td>按天 / 按商品 / 按品类</td><td><button class="action" data-rule="'+i+'">编辑规则</button></td></tr>').join('');
if(tab==='versions')$('#tbody').innerHTML=[['草稿 12 · R3','V20261225.01','索引就绪','8','<button class="action" data-open="checks">发布检查</button><button class="action" data-open="publish">发布生效</button>'],['草稿 11 · R2','V20261225.01','尚未构建','—','<button class="action" data-open="build">构建候选</button>'],['V20261225.01','草稿 10 · R4','当前生效','8','<button class="action" data-open="checks">查看发布记录</button>']].map(r=>'<tr><td><strong>'+r[0]+'</strong></td><td>'+r[1]+'</td><td><span class="badge">'+r[2]+'</span></td><td>'+r[3]+'</td><td>'+r[4]+'</td></tr>').join('');
$('#total').textContent='共 '+(tab==='entries'?rows.length:tab==='rules'?rules.length:3)+' 条记录';
$('.filters').style.display=tab==='entries'?'flex':'none';
}
const field=(label,name,value='',extra='')=>'<label>'+label+'<input name="'+name+'" value="'+esc(value)+'" '+extra+'></label>';
const select=(label,name,values,value)=>'<label>'+label+'<select name="'+name+'">'+values.map(v=>'<option '+(v===value?'selected':'')+'>'+v+'</option>').join('')+'</select></label>';
function open(kind,id=null){
dialogKind=kind;editing=id;const e=entries.find(e=>e.id===id);
const titles={entry:id?'编辑知识':'新增知识',view:'知识详情',rule:id!==null?'编辑指标规则':'新增指标规则',draft:'新建草稿',calculate:'校验与试算',search:'候选检索与试问',build:'构建候选索引',checks:'发布检查',publish:'确认发布生效',versions:'草稿与版本'};
$('#dialogTitle').textContent=titles[kind];$('#dialogHint').textContent='当前草稿 12 · R3 · 源版本 V20261225.01';
$('#submit').hidden=['view','checks','versions'].includes(kind);
$('#submit').textContent=({entry:'保存知识',rule:'保存指标规则',draft:'创建草稿',calculate:'开始校验与试算',search:'检索候选知识',build:'确认构建',publish:'确认发布'})[kind]||'保存';
let html='';
if(kind==='entry')html='<p class="modal-note">保存到当前草稿。完成候选构建与发布后，看板和经营问数才会使用本次修改。</p><div class="grid">'+select('知识类型','type',['指标口径','业务别名','问法库','数据库字段口径'],e?.type)+field('知识标题 *','title',e?.title,'required maxlength="120"')+'<label class="full">知识正文 *<textarea name="body" rows="6" required maxlength="4000" placeholder="填写业务含义、统计口径或代表性问法">'+esc(e?.body)+'</textarea></label>'+select('关联目标','target',rules.map(r=>r[0]),e?.target)+select('预期意图（问法库适用）','intent',['查数','口径说明','澄清'])+'<label class="full check"><input name="enabled" type="checkbox" '+(e?.enabled!==false?'checked':'')+'>下次构建纳入索引</label></div>';
if(kind==='view')html='<div class="detail-row"><span>'+e.type+'</span><span>'+e.target+'</span><span>'+(e.enabled?'纳入索引':'不纳入索引')+'</span></div><h3 class="section-title">'+esc(e.title)+'</h3><p class="read-body">'+esc(e.body)+'</p>';
if(kind==='rule'){let r=rules[id]||[];html='<p class="modal-note">编辑草稿指标口径，当前生效版本继续使用原规则。</p><div class="grid">'+field('指标标识 *','metric',r[1],'required')+field('指标名称 *','label',r[0],'required')+select('计算方式','operation',['基础聚合','指标相加','指标相减','指标比率'],r[2])+select('成功事件','event',['支付成功','退款成功'])+select('统计时间','time',['成功事件时间','下单时间'])+select('统计字段','value',['明细金额','订单标识'])+select('聚合方式','aggregation',['求和','计数','去重计数'])+'<label class="full check"><input type="checkbox" checked>按天 <input type="checkbox" checked>按商品 <input type="checkbox" checked>按品类</label></div>';}
if(kind==='draft')html='<p class="modal-note">从当前生效版本复制知识与规则，创建独立草稿。新草稿不会直接影响线上查询。</p>'+select('源版本','version',['V20261225.01（当前生效）']);
if(kind==='calculate')html='<div class="grid">'+field('开始日期','from','2026-12-01','type="date" required')+field('结束日期','to','2026-12-28','type="date" required')+'</div><div id="result" class="empty-state">选择日期后校验规则并查看草稿试算结果。</div>';
if(kind==='search')html='<p class="modal-note">只查询所选候选版本，不影响当前生效知识。</p><div class="grid">'+select('候选版本','version',['草稿 12 · R3（索引就绪）'])+select('知识类型','type',['指标口径','业务别名','问法库','数据库字段口径'])+'<label class="full">检索内容或试问问题<input name="question" placeholder="例如，本周各品类的净支付金额是多少？" required></label></div><div id="result" class="empty-state">检索结果在当前弹窗中展示。</div>';
if(kind==='build')html='<p class="modal-note">将草稿 12 · R3 中启用的 8 条知识构建为候选索引，包含当前指标规则快照。</p><p>构建成功后，可检索、试问与检查发布条件。构建不会自动发布。</p>';
if(kind==='checks'||kind==='publish')html='<p class="modal-note">'+(kind==='publish'?'发布后，看板与经营问数将切换至此候选版本。请核对以下检查结果。':'以下为原型示例检查结果，真实发布时由后端执行校验。')+'</p><ul class="checks">'+['候选索引入库|8 条知识向量已入库','语义检索可见|逐条检查候选知识可检索性','代表性问法|按候选版本检查代表性问法','口径对账|比较新旧规则试算结果'].map(x=>{const [a,b]=x.split('|');return '<li>✓ '+a+'<small>'+b+'</small></li>'}).join('')+'</ul>';
$('#fields').innerHTML=html;$('#modal').showModal();
}
document.addEventListener('click',e=>{let b=e.target.closest('button');if(!b)return;
if(b.dataset.tab){tab=b.dataset.tab;document.querySelectorAll('[data-tab]').forEach(x=>x.classList.toggle('active',x===b));render()}
if(b.dataset.open==='versions'){tab='versions';document.querySelector('[data-tab=versions]').click();return}
if(b.dataset.open)open(b.dataset.open);
if(b.dataset.edit)open('entry',Number(b.dataset.edit));
if(b.dataset.view)open('view',Number(b.dataset.view));
if(b.dataset.rule!==undefined)open('rule',Number(b.dataset.rule));
if(b.classList.contains('close'))$('#modal').close();
if(b.id==='searchBtn')render();
if(b.id==='reset'){$('#keyword').value='';$('#type').value='';$('#status').value='';render()}
if(b.id==='refresh')toast('列表已刷新（原型示例）');
});
$('#form').addEventListener('submit',e=>{e.preventDefault();const d=Object.fromEntries(new FormData(e.target));
if(dialogKind==='entry'){let t=rules.find(r=>r[0]===d.target);let item={title:d.title,body:d.body,type:d.type,target:d.target,code:t?.[1]||'LINE_AMOUNT',enabled:!!d.enabled};if(editing)Object.assign(entries.find(e=>e.id===editing),item);else entries.push({id:Date.now(),...item});render()}
if(dialogKind==='calculate'){$('#result').innerHTML='<span class="badge">示例校验通过</span><p class="read-body">支付金额 ¥18,620.00　退款金额 ¥860.00<br>净支付金额 ¥17,760.00</p>';return}
if(dialogKind==='search'){$('#result').innerHTML='<p class="read-body"><strong>净支付金额统计口径</strong><br>支付金额减去退款金额，按成功事件发生时间统计。<br><small>原型示例结果 · 草稿 12 · R3</small></p>';return}
$('#modal').close();toast('原型操作已演示，未提交真实数据');
});
render();
