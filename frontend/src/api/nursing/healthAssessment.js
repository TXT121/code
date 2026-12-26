import request from '@/utils/request'

// 查询 AI 环境诊断报告列表
export function listHealthAssessment(query) {
  return request({
    url: '/nursing/healthAssessment/list',
    method: 'get',
    params: query
  })
}

// 查询环境诊断报告详情
export function getHealthAssessment(id) {
  return request({
    url: '/nursing/healthAssessment/' + id,
    method: 'get'
  })
}

// 一键生成 24h 室内环境 AI 诊断报告（含超时降级兜底）
export function diagnoseEnv(data) {
  return request({
    url: '/nursing/healthAssessment/diagnose',
    method: 'post',
    data: data
  })
}

// 新增健康评估（兼容保留）
export function addHealthAssessment(data) {
  return request({
    url: '/nursing/healthAssessment',
    method: 'post',
    data: data
  })
}

// 修改健康评估
export function updateHealthAssessment(data) {
  return request({
    url: '/nursing/healthAssessment',
    method: 'put',
    data: data
  })
}

// 删除诊断报告
export function delHealthAssessment(id) {
  return request({
    url: '/nursing/healthAssessment/' + id,
    method: 'delete'
  })
}

// 移动端 / 小程序免微信演示登录
export function memberDemoLogin(data) {
  return request({
    url: '/member/user/login',
    method: 'post',
    headers: { isToken: false },
    data: data
  })
}

// 移动端查询全部监测点位实时遥测与 IAQ 评估
export function getMemberDevices(memberToken) {
  return request({
    url: '/member/user/devices',
    method: 'get',
    headers: { isToken: false, authorization: memberToken }
  })
}

// 移动端查询近期环境预警流
export function getMemberAlerts(params, memberToken) {
  return request({
    url: '/member/user/alerts',
    method: 'get',
    params: params,
    headers: { isToken: false, authorization: memberToken }
  })
}

// 移动端获取最新 AI 环境诊断报告
export function getMemberLatestDiagnosis(iotId, memberToken) {
  return request({
    url: '/member/user/diagnosis/latest',
    method: 'get',
    params: { iotId },
    headers: { isToken: false, authorization: memberToken }
  })
}

// 移动端一键生成 AI 诊断报告
export function generateMemberDiagnosis(data, memberToken) {
  return request({
    url: '/member/user/diagnosis/generate',
    method: 'post',
    data: data,
    headers: { isToken: false, authorization: memberToken }
  })
}
