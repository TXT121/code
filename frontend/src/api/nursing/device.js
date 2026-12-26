import request from '@/utils/request'

// 查询设备列表（按产品）
export function getDeviceList(val) {
  return request({
    url: '/nursing/device/list?productKey=' + val,
    method: 'get'
  })
}

// 查询设备列表（分页/筛选）
export function listDevice(query) {
  return request({
    url: '/nursing/device/list',
    method: 'get',
    params: query
  })
}

// 按主键查询设备
export function getDeviceById(id) {
  return request({
    url: '/nursing/device/' + id,
    method: 'get'
  })
}

// 查询设备详情
export function getDevice(data) {
  return request({
    url: '/nursing/device/queryDeviceDetail',
    method: 'post',
    data: data
  })
}

// 查看产品的 6 类环境物模型定义
export function getPublishedList(params) {
  return request({
    url: '/nursing/device/queryThingModelPublished',
    method: 'post',
    data: params || {}
  })
}

// 查询设备 6 类环境参数最新运行状态
export function getPropertyStatusList(params) {
  return request({
    url: '/nursing/device/queryDevicePropertyStatus',
    method: 'post',
    data: params
  })
}

// 获取设备采集历史数据分页列表
export function getDataList(params) {
  return request({
    url: '/nursing/data/list',
    method: 'get',
    params
  })
}

// 注册环境监测终端
export function addDevice(data) {
  return request({
    url: '/nursing/device/register',
    method: 'post',
    data: data
  })
}

// 修改设备
export function updateDevice(data) {
  return request({
    url: '/nursing/device',
    method: 'put',
    data: data
  })
}

// 删除设备（按 iotId / id）
export function delDevice(params) {
  return request({
    url: '/nursing/device',
    method: 'delete',
    data: params
  })
}

// 批量删除设备
export function delDeviceByIds(ids) {
  return request({
    url: '/nursing/device/' + ids,
    method: 'delete'
  })
}

// 同步 OneNET 产品列表到 Redis
export function syncProductList() {
  return request({
    url: '/nursing/device/syncProductList',
    method: 'post'
  })
}

// 查询 OneNET 产品列表
export function allProduct() {
  return request({
    url: '/nursing/device/allProduct',
    method: 'get'
  })
}

// 远程下发传感器预警阈值指令（占位）
export function sendThresholdCommand(data) {
  return request({
    url: '/nursing/device/command/threshold',
    method: 'post',
    data: data
  })
}

// 查询设备当前生效的 6 类参数阈值配置
export function getDeviceThresholds(iotId) {
  return request({
    url: '/nursing/device/command/threshold/' + iotId,
    method: 'get'
  })
}

// 查询数据接入管道运行指标（阶段 3）
export function getIngestMetrics() {
  return request({
    url: '/iot/onenet/metrics',
    method: 'get'
  })
}

// 查询全量节点 Redis 实时快照（阶段 3）
export function getLiveSnapshots() {
  return request({
    url: '/iot/onenet/snapshots',
    method: 'get'
  })
}
