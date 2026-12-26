# 炒锅 / 通用厨具 3.1.0（单模组整合版）

单一模组 ID `wok_delight`，只产出一个 JAR：

```
dist/wok_delight-3.1.0+26.4.1.jar
```

依赖（客户端和服务端都要装）：Minecraft 26.4.1、Java 25、Fabric Loader ≥0.19.5、Fabric API、Farmer's Delight Refabricated 26.4-3.6.32+、Diegesis 1.0.0-beta.29+、Hands-On Delight 1.9.2+。

**安装规则**：`mods` 里只能放这一个炒锅/厨具 JAR，删掉所有旧的 `wok_delight` 和 `wok_in_motion` JAR。`order_rail` 与本模组无代码耦合，可照常共存。

---

## 1. 成品菜建模已去掉，碎菜碎片与原材料下锅效果完整保留

明确区分两样东西：
- **“成品菜建模” = 自定义碗菜立体模型 `wok_delight:stir_fried_cabbage`**：已彻底删除模型文件、物品模型定义和配方结果上的 `item_model` / `item_name` 覆盖组件。成品本身在预览徽章与配方书中显示 `result` 指定物品自己的真实图标/模型与名字。
- **“碎菜 / 食材碎片” = `3.0.11` 里 `WokPalette.plate` 用真实食材像素切出的 48 块立体碎片（`dish_0..47`）**：已从 `3.0.11` 原样恢复（`WokPalette.plate`、场景 `dish_*` 节点、`showDish` 与 `cuts` 缓存逻辑全部恢复）。
- **未出菜时原材料下锅的效果**：同样保持 `3.0.11` 原样——`item_0..5` 恢复 `slot.display = "flat"`，按原版 `places` 排布位置与 `pieceSize` 缩放（`moveTo(pos[0], -6.45 + k*0.07, pos[1])`）、颠锅 `flipDegrees` 翻面、锅铲扫动 `push_i` 抛物线跳动、油膜油泡与油烟/热气粒子、锅铲/锅柄高亮全部与 `3.0.11` 一致；汤面与泡沫保持透明。

**容器内模式（按厨具种类不同）**：
- `fragments`（炒锅默认）：下锅时原版食材排布 + 出菜时 `WokPalette.plate` 的 48 块碎菜碎片（清理 `broth` 浮块，只显示这 48 块碎菜）。
- `icons`（蒸锅等其他厨具默认）：固定位置显示槽位里的真实食材图标，不画碎菜建模与汤面浮块。
- `native`：完全交给 Hands-On 原生 `PotBehavior` 画图标与汤面浮块。

**重进/重开渲染错误修复（不改变正常游玩画面）**：
- 每帧在 `delegate.frame` 之后清掉 `item_*` 上 `PotBehavior` 额外设置的 `visual`，避免槽位图标与 `visual` 叠成双图标。
- 非空槽在未出菜时强制保持可见并每帧落位到 `places` 坐标，避免重进时 `PotBehavior` 误播投料飞入动画隐藏 `item_*` 导致位置停在飞入/melt 坐标。
- `onSceneReady` 重置 `plated`/`cuts` 并先隐藏全部 `dish_*`，随后立即用当前槽位更新 `cuts` 并刷新 `showDish`；`onClose` 隐藏全部 `dish_*` 并重置 `plated`，杜绝旧会话碎片残留在世界里或与原生餐品叠显。
- `WokLoadMixin` 对任意 `CookwareBlock` 在 `BlockEntityType.create` 时恢复 `WokBlockEntity` 再读 NBT。
- **已有成品时退出重进不再切成品 icon**：服务端在 `tick` 和 `onSlotChanged` 中把最后一次非空食材栈通过 `WokBlockEntity.recordIngredients` 记录到方块实体字段 `lastIngredients`（食物被消耗成 `meal` 后不清空），随 `saveAdditional` 写入磁盘 NBT、随 `saveWithoutMetadata`/`getUpdateTag` 进入区块包和方块更新包，客户端在 `loadAdditional` 恢复。客户端 `cuts` 为空且已有成品时立即从方块实体的 `lastIngredients` 恢复真实食材列表再调 `WokPalette.plate` 切出**食材碎菜**；若恢复数据晚到几刻，用 `platedFromIngredients` 标记检测并在食材清单到达后自动重切一次，不会一直停留在成品 icon 兜底画面。

## 2. 通用配方系统（任意模组物品 → 任意模组物品）

新增配方类型与序列化器：

```
"type": "wok_delight:kitchenware"
```

配方放进数据包的 `data/<命名空间>/recipe/<名称>.json`（模组自带示例在 `src/main/resources/data/wok_delight/recipe/`）。

### JSON 字段

| 字段 | 类型 / 默认值 | 说明 |
|---|---|---|
| `type` | `"wok_delight:kitchenware"` | 必填 |
| `cookware` | 字符串，默认 `"wok"`，支持 `"*"` | 厨具**种类**（`kind`）。只有 `kind` 相同的厨具方块会匹配并显示这条配方；`"*"` 表示所有厨具都能做 |
| `ingredients` | 数组，**1～6 个** `Ingredient` | 每个元素对应一个非空食材槽里的 **1 个物品**。支持任意模组物品 `"modid:item"`、标签 `"#namespace:tag"`、对象 `{"item": "..."}` / `{"tag": "..."}` 或数组。需要 2 个卷心菜就写两条相同项 |
| `result` | `ItemStackTemplate` | 产出物品，格式 `{"id": "modid:item", "count": 2}`（可加 `components`）。任意模组物品、任意数量 |
| `container` | `ItemStackTemplate`，默认 `minecraft:bowl` | 盛出容器，可以是任意模组的容器物品（碗、杯、盘等）；存进 `mealContainerStack` 走原生容器校验盛出 |
| `cooking_time`（兼容 `cookingtime`） | 整数 tick，默认 140 | 单份烹饪时间 |
| `experience` | 浮点，默认 0.0 | 经验 |
| `recipe_book_tab` | `meals` / `drinks` / `misc` | 配方书分类 |
| `group` | 字符串，默认空 | 配方分组 |

示例（模组 A 的物品 + 原版物品 → 模组 B 的物品 ×2）：

```json
{
  "type": "wok_delight:kitchenware",
  "cookware": "wok",
  "ingredients": ["farmersdelight:cabbage_leaf", "minecraft:wheat"],
  "result": { "id": "minecraft:golden_apple", "count": 2 },
  "container": { "id": "minecraft:bowl" },
  "cooking_time": 100,
  "experience": 0.5
}
```

### 匹配、调用与显示原理

- `KitchenwareRecipe` 继承 FD 的 `CookingPotRecipe`，并声明自己的 `RecipeType` 与 `RecipeSerializer`。`RecipeManager` 正常加载这些 JSON（走官方 `MapCodec` 解析，字段校验 1～6 个原料）。
- **客户端同步**：通过 Hands-On Delight 自带的 `KitchenRecipes.sync` / `KitchenRecipes.all` 配方同步通道下发完整配方（MC 26.4.1 原版网络包只同步 `RecipeDisplay` 不再下发完整配方对象，所以必须走这条通道才能在客户端匹配与显示）。读取用 `KitchenRecipes.all(level, TYPE)`，客户端与服务端一致。
- **按种类调用**：`CookingPotWokMixin` 把 `KitchenPot` 的 `handson$recipes` / `handson$findRecipe` 和 `getMatchingRecipe` 接到当前方块 `kind` 过滤后的配方列表（普通原版 FD 厨锅保持 `Platform.cookingRecipes` 不受影响）。因此：
  - **配方书（`book_open` / `PotBook`）**：只列出当前厨具 `kind` 对应的配方，显示真实的 `result` 物品图标与名字、所有模组原料图标、容器图标和秒数；点配方自动投料（`PotLogic.fill` 按 `Ingredient` 从背包找物投槽）和本类锅做菜时定位到当前页都走这条接口。
  - **场景界面 / GUI**：预览徽章用 `preview` 自绘 `SceneDraw.item` 画完整 `ItemStack`（含组件和模组模型），悬停显示真实成品名和剩余秒数；槽位悬停显示真实槽内物品名。
  - **原版/GUI 显示数据结构**：`display()` 返回 `ShapelessCraftingRecipeDisplay`（含每个原料 `SlotDisplay`、`result` 的 `ItemStackSlotDisplay`、对应厨具 `craftingStation`），`placementInfo()` 返回 `PlacementInfo.create(ingredients)`，`recipeBookCategory()` 返回 `FURNACE_FOOD`，任何读取原版 `RecipeDisplay` 的界面或 JEI/EMI 类查看器都能拿到正确的输入与输出展示数据。
- **匹配算法**：按非空槽物品多重集精确匹配（`matchesInput` 回溯匹配，重叠标签/物品多解时回溯找解，不会因为先后顺序漏配；槽内多余食材不匹配）。同种类下若两份原料完全相同的配方重复，按配方 ID 排序取第一条，建议每种厨具同一组原料只写一条产出。
- **步骤规则**：`sequence: true`（炒锅默认）执行“3 次翻炒 → 1 次颠锅 → 3 次翻炒”并在完成前冻结末段出菜，步骤与配方 ID 存进方块实体 NBT；`sequence: false`（如蒸锅）直接走 `PotLogic` 正常搅拌与计时烹饪，不被炒锅步骤卡住。

## 3. 自定义厨具方块（任意种类、可重复 kind）

启动时模组会读取并自动生成配置文件：

```
config/wok_delight/cookwares.json
```

文件是一个 JSON 数组，默认包含 `wok_delight:wok`（炒锅）和 `wok_delight:steamer`（蒸锅）两项。你可以往里加任意多个方块，**也可以让多个不同方块使用同一个 `kind`（可重复）**，它们会共享该 `kind` 的配方，但各自保留自己的容器内显示方式与动作设置。

示例（新增两个不同方块，都属于 `wok` 种类；再加一个大蒸锅属于 `steamer` 种类）：

```json
[
  { "id": "wok_delight:wok", "kind": "wok", "interior": "fragments", "sequence": true },
  { "id": "wok_delight:steamer", "kind": "steamer", "interior": "icons", "sequence": false },
  {
    "id": "wok_delight:iron_wok",
    "kind": "wok",
    "interior": "fragments",
    "sequence": true,
    "name": "精铁炒锅",
    "block_model": "wok_delight:block/wok",
    "item_model": "wok_delight:block/wok",
    "base_block": "wok_delight:wok",
    "scene_model": "wok_in_motion:diegesis/wok"
  },
  {
    "id": "mypack:big_steamer",
    "kind": "steamer",
    "interior": "native",
    "sequence": false,
    "name": "大蒸锅"
  }
]
```

### 字段说明

- `id`（必填）：新方块的注册 ID（`namespace:path`）。修改内置 `wok_delight:wok` / `wok_delight:steamer` 的条目时 `id` 保持不变。
- `kind`：厨具种类字符串，和配方的 `cookware` 对应。
- `interior`：`fragments` / `icons` / `native`（每种厨具的容器内绘制方式）。
- `sequence`：是否启用炒锅三段步骤规则。
- `name`（可选）：直接给中文/任意字面名称；不写则读语言文件 `block.<namespace>.<path>`。
- `block_model`：世界里和场景内默认用的方块模型路径（`namespace:block/...` 或 `namespace:diegesis/...` 对应 `models/` 下的 JSON）。配置新增的方块无需手写 `blockstates/*.json`，模组通过 Fabric `ModelLoadingPlugin` 的 `registerBlockStateResolver` 给所有方块状态绑定该模型，并在 `items` 模型加载时给 `BlockItem` 指定 `item_model`，不会出现缺失变体或紫黑方块。
- `base_block`（可选，默认 `wok_delight:wok`）：保留兼容字段。
- `scene_model`：Diegesis 场景里锅体的模型 ID（会自动调用 `DiegesisClient.registerModel`）。
- `scene`（可选）：自定义场景 ID（默认炒锅用 `handson_delight:wok_workshop`，其余厨具共用 `wok_delight:cookware`）。
- `shape`（可选）：`floor`、`depth`、`spoon_end`、`rim`、`lean`、`liquid` 微调 Hands-On `PotBehavior.Shape` 容器几何参数。

内置 `wok` 保留原有模型/碰撞箱/语言文件；新增自定义方块会进入创造模式“功能方块”物品栏。额外自定义方块要掉出方块自身，可在数据包 `data/<ns>/loot_table/blocks/<name>.json` 配掉落表，要合成就在 `data/<ns>/recipe/` 配 `minecraft:crafting_shaped`。

**联机注意**：因为配置会决定注册哪些方块 ID，服务端和客户端必须使用**完全相同**的 `config/wok_delight/cookwares.json`。配方 JSON 则由服务端数据包加载并通过 `KitchenRecipes` 同步给客户端，不需要手动拷到客户端。

## 4. 工程结构与验证命令

- 构建环境：JDK 25。`build.gradle` 用 Loom `net.fabricmc.fabric-loom`（免重映射，Gradle 9.9.4），依赖 JAR 在 `libs/` 内自包含。

```bash
# 编译、运行全部无头测试（SceneCheck，含配方 codec/网络编解码往返/回溯匹配/种类过滤/碎片场景节点检查），输出 JAR 到 dist/
./gradlew build

# 无头专用服务端实测：预置 4 个厨具方块配置（含可重复 kind）+ 跨模组数据包配方，启动到 Done 后停机检查零注册/配方错误
python server_check.py

# 真实客户端启动实测：只放 4 个依赖模组 + 本模组单 JAR，预置自定义厨具配置，检查入口/Mixin/模型变体加载和 32 个场景加载
python launch_check.py
```

自动检查覆盖了：字节码与编译、无头逻辑与配方编解码、真实服务端方块/配方数据包加载、真实客户端模型变体与场景加载。**进入世界后的实际翻炒手感、食材碎片与成品图标目视效果、以及锅内有物时退出重进的画面效果，请进游戏实际摆放操作确认。**
