const $=s=>document.querySelector(s), esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
let categories=['家居收纳','数码影音','餐厨水具','服饰鞋包'];
let products=[
{id:1,code:'HOME-001',name:'棉麻收纳篮',category:'家居收纳',description:'棉麻编织，衣物杂物分类收纳',status:'在售',images:['basket.jpg']},
{id:2,code:'DIGITAL-001',name:'无线降噪耳机',category:'数码影音',description:'头戴式设计，轻盈舒适',status:'在售',images:['digital.png']},
{id:3,code:'HOME-002',name:'奶油蘑菇台灯',category:'家居收纳',description:'柔光调节，床头阅读',status:'在售',images:['home.png']},
{id:4,code:'DIGITAL-002',name:'桌面充电线',category:'数码影音',description:'短线设计，减少桌面缠绕',status:'在售',images:['cable.jpg']},
{id:5,code:'HOME-003',name:'编织收纳篮',category:'家居收纳',description:'日常整理收纳',status:'在售',images:['basket.jpg']},
{id:6,code:'HOME-004',name:'暖光床头灯',category:'家居收纳',description:'卧室照明',status:'下架',images:['home.png']}
];
let skus=products.map((p,i)=>({id:i+1,productId:p.id,code:'SKU-'+String(i+1).padStart(4,'0'),name:p.name,specification:['原色 / 中号','深灰 / 标准版','奶油白 / 暖光','黑色 / 0.3m','原色 / 大号','奶油白 / 标准版'][i],price:[129,399,159,60,169,139][i],stock:[80,46,120,200,35,0][i],reserved:[6,3,12,18,2,0][i],status:p.status}));
let tab='sku',type='',editId=null,draftImages=[],stockSearched=false;
const options=(items,value)=>items.map(x=>'<option '+(x===value?'selected':'')+'>'+esc(x)+'</option>').join('');
const field=(title,name,value='',extra='')=>'<label>'+title+'<input name="'+name+'" value="'+esc(value)+'" '+extra+'></label>';
const select=(title,name,items,value)=>'<label>'+title+'<select name="'+name+'">'+options(items,value)+'</select></label>';
function notice(text){$('#toast').textContent=text;$('#toast').style.display='block';setTimeout(()=>$('#toast').style.display='none',2400)}
function refreshOptions(){$('#categoryFilter').innerHTML='<option value="">全部分类</option>'+options(categories);$('#categoryCount').textContent=categories.length;$('#productCount').textContent=products.length;$('#skuCount').textContent=skus.length}
function render(){
 const kw=$('#keyword').value.trim().toLowerCase(),cat=$('#categoryFilter').value,status=$('#statusFilter').value;
 let rows=tab==='category'?categories.map((name,i)=>({id:i+1,name,code:'CAT-'+String(i+1).padStart(3,'0'),status:'启用'})):tab==='product'?products:skus;
 rows=rows.filter(r=>{const p=tab==='sku'?products.find(p=>p.id===r.productId):r;return (!kw||(r.name+r.code+(r.specification||'')).toLowerCase().includes(kw))&&(!cat||p.category===cat||tab==='category'&&r.name===cat)&&(!status||r.status===status)});
 const heads=tab==='sku'?['SKU 编码','名称 / 规格','售价','状态','实存','预占','可售','操作']:tab==='product'?['商品编码','商品名称','分类','SKU 数','状态','操作']:['分类编码','分类名称','商品数','状态','操作'];
 $('#thead').innerHTML='<tr>'+heads.map(x=>'<th>'+x+'</th>').join('')+'</tr>';
 $('#tbody').innerHTML=rows.map(r=>{
 const p=tab==='sku'?products.find(p=>p.id===r.productId):r;
 const thumb=p.images?.length?'<img class="thumb" src="'+esc(p.images[0])+'" alt="'+esc(p.name)+'">':'<span class="thumb no-image">暂无图</span>';
 const badge='<span class="badge '+(r.status==='下架'?'off':'')+'">'+r.status+'</span>';
 if(tab==='category')return '<tr><td>'+r.code+'</td><td><strong>'+esc(r.name)+'</strong></td><td>'+products.filter(p=>p.category===r.name).length+'</td><td>'+badge+'</td><td><button class="action" data-edit="category" data-id="'+r.id+'">编辑分类</button></td></tr>';
 if(tab==='product')return '<tr><td>'+esc(r.code)+'</td><td><div class="product-cell">'+thumb+'<div><strong>'+esc(r.name)+'</strong></div></div></td><td>'+esc(r.category)+'</td><td>'+skus.filter(s=>s.productId===r.id).length+'</td><td>'+badge+'</td><td><button class="action" data-edit="product" data-id="'+r.id+'">编辑商品</button></td></tr>';
 return '<tr><td>'+esc(r.code)+'</td><td><div class="product-cell">'+thumb+'<div><strong>'+esc(r.name)+'</strong><small>'+esc(r.specification)+'</small></div></div></td><td>¥'+Number(r.price).toFixed(2)+'</td><td>'+badge+'</td><td>'+r.stock+'</td><td>'+r.reserved+'</td><td class="quantity">'+(r.stock-r.reserved)+'</td><td><button class="action" data-edit="sku" data-id="'+r.id+'">编辑 SKU</button><button class="action" data-edit="product" data-id="'+p.id+'">编辑商品</button><br><button class="action" data-edit="adjust" data-id="'+r.id+'">调整库存</button><button class="action" data-edit="movement" data-id="'+r.id+'">查看流水</button></td></tr>'
 }).join('')||'<tr><td class="empty" colspan="'+heads.length+'">没有符合条件的记录，请调整筛选条件。</td></tr>';
 $('#total').textContent='共 '+rows.length+' 条记录';
}
function gallery(){$('#gallery').innerHTML=draftImages.map((src,i)=>'<div class="image-tile"><img src="'+esc(src)+'" alt="商品图片 '+(i+1)+'"><div><button type="button" data-primary="'+i+'">'+(i===0?'● 主图':'设为主图')+'</button><button type="button" data-remove="'+i+'">移除</button></div></div>').join('')+'<label class="upload"><b>＋</b>上传图片<input hidden id="upload" type="file" accept="image/jpeg,image/png,image/webp" multiple></label>'}
function stockResults(){
 let rows=skus.filter(s=>{let p=products.find(p=>p.id===s.productId);let kw=$('#stockKeyword').value.trim();return (!kw||(s.code+s.name+p.name).includes(kw))&&(!$('#stockCategory').value||p.category===$('#stockCategory').value)&&(!$('#stockStatus').value||s.status===$('#stockStatus').value)});
 $('#stockResults').innerHTML='<p class="stock-summary">查询到 '+rows.length+' 条 SKU</p><div class="table-scroll"><table><thead><tr><th>SKU / 所属商品</th><th>实存</th><th>预占</th><th>可售</th><th>状态</th></tr></thead><tbody>'+rows.map(s=>'<tr><td>'+esc(s.code)+'<small>'+esc(s.name)+' / '+esc(s.specification)+'</small></td><td>'+s.stock+'</td><td>'+s.reserved+'</td><td class="quantity">'+(s.stock-s.reserved)+'</td><td>'+s.status+'</td></tr>').join('')+'</tbody></table></div>';
}
function open(kind,id=null){
 type=kind;editId=id;let p=products.find(p=>p.id===id)||{},s=skus.find(s=>s.id===id)||{};
 const titles={category:'分类',product:'商品',sku:'SKU',stock:'库存查询',adjust:'调整库存',movement:'库存流水'};
 $('#dialogTitle').textContent=['stock','adjust','movement'].includes(kind)?titles[kind]:(id?'编辑':'新增')+titles[kind];
 $('#dialogHint').textContent=kind==='product'?'维护商品基本信息和图片，保存后更新当前目录。':kind==='stock'?'按关键词、分类和状态查看实存、预占与可售数量。':kind==='sku'?'维护所属商品、销售规格和价格。':'填写并核对以下内容。';
 $('#submit').hidden=['stock','movement'].includes(kind);$('#submit').textContent=kind==='adjust'?'确认调整':'保存'+(titles[kind]||'');$('#modal').style.width=kind==='stock'?'880px':'740px';
 let html='';
 if(kind==='category')html='<div class="grid">'+field('分类编码 <span>*</span>','code',id?'CAT-'+String(id).padStart(3,'0'):'','required '+(id?'readonly':''))+field('分类名称 <span>*</span>','name',id?categories[id-1]:'','required maxlength="100"')+select('分类状态','status',['启用','停用'],'启用')+'</div>';
 if(kind==='product'){
 draftImages=[...(p.images||[])];
 html='<div class="grid">'+field('商品编码 <span>*</span>','code',p.code,'required '+(id?'readonly':''))+field('商品名称 <span>*</span>','name',p.name,'required maxlength="100"')+select('商品分类 <span>*</span>','category',categories,p.category)+select('商品状态','status',['在售','下架'],p.status)+'<label class="full">商品描述<textarea name="description" maxlength="2000">'+esc(p.description||'')+'</textarea></label></div><div class="section-title">商品图片</div><div class="gallery" id="gallery"></div><p class="help">支持 JPG、PNG、WebP，最多 10 张。可设为主图或移除，修改在保存商品后生效。</p>';
 }
 if(kind==='sku')html='<div class="grid">'+field('SKU 编码 <span>*</span>','code',s.code,'required '+(id?'readonly':''))+field('SKU 名称 <span>*</span>','name',s.name,'required')+select('所属商品 <span>*</span>','productId',products.map(p=>p.name),products.find(p=>p.id===s.productId)?.name)+field('销售规格','specification',s.specification)+field('售价（元）<span>*</span>','price',s.price??'','required type="number" min="0" step="0.01"')+select('SKU 状态','status',['在售','下架'],s.status)+'</div>';
 if(kind==='stock')html='<div class="stock-filters"><label>关键词<input id="stockKeyword" placeholder="SKU 编码或商品名称"></label><label>分类<select id="stockCategory"><option value="">全部分类</option>'+options(categories)+'</select></label><label>状态<select id="stockStatus"><option value="">全部状态</option><option>在售</option><option>下架</option></select></label><button type="button" class="primary" id="queryStocks">查询库存</button></div><div id="stockResults"><p class="empty">设置查询条件后，点击“查询库存”查看结果。</p></div>';
 if(kind==='adjust')html='<p style="margin-bottom:20px">'+esc(s.name)+' / '+esc(s.specification)+'　当前实存 '+s.stock+'，预占 '+s.reserved+'</p><div class="grid">'+field('调整数量 <span>*</span>','quantity','','required type="number" step="1"')+select('调整原因','reason',['补货','盘点','损耗','其他'])+'<label class="full">备注 <span>*</span><textarea name="remark" required maxlength="500"></textarea></label></div><p class="help">正数增加实存，负数减少实存。调整后实存不能低于预占数量。</p>';
 if(kind==='movement')html='<p>'+esc(s.name)+' / '+esc(s.code)+'</p><p class="empty">当前原型未提供库存流水示例。</p>';
 $('#fields').innerHTML=html;if(kind==='product')gallery();$('#modal').showModal();
}
document.addEventListener('click',e=>{
 const b=e.target.closest('button');if(!b)return;
 if(b.dataset.open)open(b.dataset.open);
 if(b.dataset.edit)open(b.dataset.edit,Number(b.dataset.id));
 if(b.dataset.tab){tab=b.dataset.tab;document.querySelectorAll('[data-tab]').forEach(x=>x.classList.toggle('active',x===b));render()}
 if(b.classList.contains('close'))$('#modal').close();
 if(b.id==='search')render();
 if(b.id==='reset'){$('#keyword').value='';$('#categoryFilter').value='';$('#statusFilter').value='';render()}
 if(b.id==='refresh'){render();notice('目录已刷新')}
 if(b.id==='queryStocks')stockResults();
 if(b.dataset.remove!==undefined){draftImages.splice(Number(b.dataset.remove),1);gallery()}
 if(b.dataset.primary!==undefined){draftImages.unshift(draftImages.splice(Number(b.dataset.primary),1)[0]);gallery()}
});
$('#fields').addEventListener('change',async e=>{if(e.target.id==='upload'){let files=[...e.target.files];if(files.some(f=>!['image/jpeg','image/png','image/webp'].includes(f.type))){notice('请选择 JPG、PNG 或 WebP 图片');return}if(draftImages.length+files.length>10){notice('最多上传 10 张图片');return}for(const f of files)draftImages.push(await new Promise(resolve=>{let r=new FileReader;r.onload=()=>resolve(r.result);r.readAsDataURL(f)}));gallery()}});
$('#form').addEventListener('submit',e=>{
 e.preventDefault();if(['stock','movement'].includes(type))return;
 const d=Object.fromEntries(new FormData(e.target));
 if(type==='product'){if(editId)Object.assign(products.find(p=>p.id===editId),d,{images:[...draftImages]});else products.push({id:Date.now(),...d,images:[...draftImages]})}
 if(type==='category'){let old=categories[editId-1];if(editId){categories[editId-1]=d.name;products.filter(p=>p.category===old).forEach(p=>p.category=d.name)}else categories.push(d.name)}
 if(type==='sku'){let data={...d,price:Number(d.price),productId:products.find(p=>p.name===d.productId).id};if(editId){const old=skus.find(s=>s.id===editId);if(old.productId!==data.productId){notice('已有 SKU 的所属商品不能更改');return}Object.assign(old,data)}else skus.push({id:Date.now(),stock:0,reserved:0,...data})}
 if(type==='adjust'){let s=skus.find(s=>s.id===editId),q=Number(d.quantity);if(!q||s.stock+q<s.reserved){notice('调整数量不能为零，调整后实存不能低于预占');return}s.stock+=q}
 refreshOptions();render();$('#modal').close();notice('已保存到原型演示数据，刷新页面可重置');
});
$('#keyword').addEventListener('keydown',e=>{if(e.key==='Enter')render()});
refreshOptions();render();
