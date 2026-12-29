# 商品与库存模块手动更新说明

配套的 BusinessScreen.vue 是可整体替换的 Vue 单文件组件，沿用现有 business-client、media-client、会话和金额格式化函数。正式页面未被覆盖。

## 1. 保存当前文件并替换

在仓库根目录执行以下 PowerShell 命令。第一条生成带时间戳的本地备份，第二条应用配套代码。

```powershell
$backupDirectory = Join-Path (Get-Location) ('.superpowers/manual-inventory-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Path $backupDirectory | Out-Null
Copy-Item -LiteralPath frontend/admin/BusinessScreen.vue -Destination (Join-Path $backupDirectory 'BusinessScreen.vue')
Copy-Item -LiteralPath docs/guides/admin-inventory/BusinessScreen.vue -Destination frontend/admin/BusinessScreen.vue
```

也可以在编辑器中复制本目录 BusinessScreen.vue 的完整内容，覆盖 frontend/admin/BusinessScreen.vue。其相对导入是按正式目录编写的，不能从本说明目录直接导入运行。

## 2. 理解代码中的对应关系

- activeEditor 和 openEditor 控制新增分类、商品、SKU、库存查询、库存调整及流水弹窗。原生 dialog 使用 showModal 打开，提供背景遮罩和键盘焦点约束。
- 分类、商品、SKU 表单沿用原有保存函数。列表上的编辑按钮根据对应 ID 填充表单。
- visibleSkus、visibleProducts 和 visibleCategories 提供每页 10 条的本地分页。搜索和筛选作用于当前 catalog 接口已加载的数据，原接口最多返回 200 条 SKU。库存查询弹窗沿用后端分页接口查询。
- thumbnails 使用商品 ID 作为键，通过已有后台图片接口查询主图。当前页最多查询 10 个去重后的商品。无主图时显示“暂无图”，加载失败给出提示。
- SKU 行通过 s.productId 查找所属商品图片。商品行通过 p.id 查找自身图片。一行只展示一张主图，显示为 48×48 的正方形。
- 商品编辑弹窗保留图库上传、顺序、主图、移除和未关联资产清理功能。

核心模板如下，完整替换文件中已包含。

```vue
<div class="product-cell">
  <img
    v-if="thumbnails[s.productId]"
    :src="thumbnails[s.productId]"
    :alt="productById(s.productId)?.name ?? s.name"
  >
  <span v-else class="no-image">暂无图</span>
  <div>
    <strong>{{ productById(s.productId)?.name ?? s.name }}</strong>
    <small>{{ s.name }} / {{ s.specification || '默认规格' }}</small>
  </div>
</div>
```

表格的一对一对应指每行名称旁展示该商品的一张主图。同一商品的多个 SKU 共享所属商品主图，仍保留现有的商品多图库模型。

## 3. 本地预览和检查

确认本机后端已运行，在仓库根目录执行。

```powershell
pnpm --dir frontend dev:admin
```

打开终端输出的地址，通常为 http://localhost:5174/admin/，登录后台并进入商品与库存。

按以下顺序检查。

1. 打开新增分类、商品、SKU 和库存查询，确认表单或查询结果只在弹窗内出现。
2. 新建商品先保存基本信息，再上传图片，指定主图并点击“保存图片关联”。新商品需要 ID 后才能关联图片。
3. 编辑已有商品，确认图片加载成功后允许编辑。上传不会立即绑定商品，修改顺序、主图或移除后点击“保存图片关联”。
4. 对照两个不同商品，确认图片分别跟随各自名称。保存图片关联后确认表格主图刷新。
5. 检查在售、下架商品，确认图片不会受公开商城可见性限制。
6. 在测试数据上验证新增、编辑、库存调整及失败重试。库存调整仍使用原来的幂等键逻辑。
7. 查询库存，检查分类、状态、上一页和下一页，打开流水并检查日期筛选。
8. 检查 Esc、关闭按钮、未保存提醒以及窄屏横向滚动。

商品基本信息与图片关联通过现有两个接口分别保存。保存其中一项不会使另一项成为同一事务，操作时以各自成功提示为准。

## 4. 构建和相关单元测试

```powershell
pnpm --dir frontend exec jest --runInBand tests/unit/business-client.test.ts tests/unit/media-client.test.ts
pnpm --dir frontend build
```

既有 business-sql.spec.cjs 使用旧的内联表单和旧流水接口模拟。若运行该浏览器测试，应增加商品图片接口的模拟响应，并把流水模拟改为 /movements/page 的 Page 结构，按弹窗内的控件更新定位。不要把旧测试的模拟接口缺失当作生产接口故障。

## 5. 部署

本次不涉及数据库结构变化。按根 README.md 的“修改代码后重新打包部署”执行前端构建、JAR 打包和 app 镜像更新。上线前仍需核对环境中没有未执行的历史迁移。

## 配套代码验证记录

配套候选文件通过独立 Vite 构建。使用模拟 API 的 Chrome 无头检查验证了页面加载、商品图片与名称对应、四种主要弹窗、编辑图片控件、库存调整和流水弹窗，无页面运行时异常。

未在真实数据库上执行新增、上传、关联、库存写入或部署。正式 frontend/admin/BusinessScreen.vue 保持原样，供你按上述步骤自行替换。
