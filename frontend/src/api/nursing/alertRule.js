import request from '@/utils/request'

// 查询报警规则列表
export function listAlertRule(query) {
  return request({
    url: '/nursing/alertRule/list',
    method: 'get',
    params: query
  })
}

// 查询报警规则详细
export function getAlertRule(id) {
  return request({
    url: '/nursing/alertRule/' + id,
    method: 'get'
  })
}

// 新增报警规则
export function addAlertRule(data) {
  return request({
    url: '/nursing/alertRule',
    method: 'post',
    data: data
  })
}

// 修改报警规则
export function updateAlertRule(data) {
  return request({
    url: '/nursing/alertRule',
    method: 'put',
    data: data
  })
}

// 删除报警规则
export function delAlertRule(id) {
  return request({
    url: '/nursing/alertRule/' + id,
    method: 'delete'
  })
}

// 手动执行 60s 心跳离线巡检
export function checkOfflineDevices(thresholdSec = 60) {
  return request({
    url: '/nursing/alertRule/checkOffline',
    method: 'post',
    params: { thresholdSec }
  })
}

// 手动触发全量快照告警评估
export function triggerAlertFilter() {
  return request({
    url: '/nursing/alertRule/triggerFilter',
    method: 'post'
  })
}
