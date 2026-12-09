# MockGo — Android 虚拟定位测试工具

基于 Android 官方测试定位机制（`ACCESS_MOCK_LOCATION` + `LocationManager` TestProvider）实现的轻量级位置与轨迹模拟应用，采用分层模块化架构与 Material 3 设计风格。

## 核心架构与功能

- **双引擎矢量 / 瓦片地图 (`feature/map`)**
  - 支持接入 **高德 Android 3D 矢量地图 SDK**（`TextureMapView`，OpenGL 无级缩放与旋转倾斜），自动完成 `WGS-84 ↔ GCJ-02` 精确坐标换算
  - 未配置 Android 平台 Key 或测试环境下自动回退至 **OSMDroid**（`OSM-DE` / `OSM-FR` / `ArcGIS World_Imagery`，支持高分屏 DPI 缩放）
  - 地图页与线路页内置快捷 **图层切换** 与 **回定位** 控制
- **多层级地点检索 (`core/data/Repositories.kt`)**
  - 支持直接坐标解析、`WGS-84 / GCJ-02 / BD-09` 互转与手动坐标输入
  - 支持高德 Web 服务 POI 检索（可选配置个人 Key），未配 Key 时自动组合 `Photon` + `Open-Meteo` + 系统 `Geocoder`，并针对中文路口（如 `A与B`）与企业简称提供拆词交汇和回退检索
- **持续位置模拟与悬浮摇杆 (`feature/simulation`)**
  - 前台服务 `SimulationService`（`foregroundServiceType="location"` + `PARTIAL_WAKE_LOCK`）持续向 `GPS_PROVIDER`、`NETWORK_PROVIDER` 与 `FUSED_PROVIDER`（API 31+）注入位置，支持后台长时运行
  - `JoystickOverlayManager` + `CircularJoystickView`：360° 模拟摇杆与四向 D-Pad 模式、速度档位切换（步行/跑步/骑行/驾车）、拖拽与状态联动
- **线路规划与 GPX 导入导出 (`feature/route`)**
  - 地图点选途经点、撤销/清空、线路保存与节点编辑（`RouteEditorActivity`）
  - 支持 GPX 1.1 导入导出（`GpxParser`）、距离/方位/海拔插值与循环播放
- **历史收藏与参数设置 (`feature/history`, `feature/settings`)**
  - Room 持久化 `location_history`、`route`、`route_point`、`search_history`，支持防抖搜索与收藏筛选
  - 移动参数（速度、间隔、精度、随机漂移、卫星数、摇杆样式/尺寸）、通用设置与权限/保活引导页

## 本地配置与构建

1. 如需启用高德 3D 矢量地图，可参考 [local.properties.example](local.properties.example) 创建 `local.properties` 并填入你的高德「Android平台」Key：
   ```properties
   AMAP_ANDROID_KEY=你的高德Android平台Key
   ```
2. 执行单测与打包：
   ```bash
   ./gradlew testDebugUnitTest assembleDebug assembleRelease
   ```

## 合规说明

本应用仅通过 Android 系统授权的开发者选项「模拟位置信息应用」接口工作，系统将保留位置对象的 `isMock` 标记。请仅用于开发调试、定位测试等合法合规场景，并遵守相关平台规则与法律法规。
