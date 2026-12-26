import request from '@/utils/request'

// 获取楼栋-房间树形点位（供设备管理级联绑定）
export function getFloorRoomTree() {
  return request({
    url: '/elder/floor/tree',
    method: 'get'
  })
}

export function getFloorBed(status) {
  return request({
    url: '/elder/floor/getRoomAndBedByBedStatus/' + status,
    method: 'get'
  })
}

export function getRootById(id) {
  return request({
    url: '/elder/room/one/' + id,
    method: 'get'
  })
}

// 查询楼栋列表
export function listFloor(query) {
  return request({
    url: '/elder/floor/list',
    method: 'get',
    params: query
  })
}

// 查询楼栋详细
export function getFloorDetails(id) {
  return request({
    url: '/elder/floor/' + id,
    method: 'get'
  })
}

// 新增楼栋
export function addFloor(data) {
  return request({
    url: '/elder/floor',
    method: 'post',
    data: data
  })
}

// 修改楼栋
export function updateFloor(data) {
  return request({
    url: '/elder/floor',
    method: 'put',
    data: data
  })
}

// 删除楼栋
export function delFloor(id) {
  return request({
    url: '/elder/floor/' + id,
    method: 'delete'
  })
}

// 获取楼栋下的监测房间列表
export function getRoomBedList(id) {
  return request({
    url: '/elder/room/getRoomsByFloorId/' + id,
    method: 'get'
  })
}

// 查询房间详细
export function getRoomDetails(id) {
  return request({
    url: '/elder/room/' + id,
    method: 'get'
  })
}

// 新增房间点位
export function addRoom(data) {
  return request({
    url: '/elder/room',
    method: 'post',
    data: data
  })
}

// 修改房间点位
export function updateRoom(data) {
  return request({
    url: '/elder/room',
    method: 'put',
    data: data
  })
}

// 删除房间点位
export function delRoom(id) {
  return request({
    url: '/elder/room/' + id,
    method: 'delete'
  })
}

// 兼容保留（供未移除的历史页面构建）
export function getBedDetails(id) {
  return request({ url: '/elder/bed/' + id, method: 'get' })
}
export function addBed(data) {
  return request({ url: '/elder/bed', method: 'post', data })
}
export function updateBed(data) {
  return request({ url: '/elder/bed', method: 'put', data })
}
export function delBed(id) {
  return request({ url: '/elder/bed/' + id, method: 'delete' })
}
export function listAllDeviceFloor(query) {
  return request({ url: '/elder/floor/getAllFloorsWithDevice', method: 'get', params: query })
}
export function getRoomBedDeviceList(id) {
  return request({ url: '/elder/room/getRoomsWithDeviceByFloorId/' + id, method: 'get' })
}
export function listAllWithNurFloor(query) {
  return request({ url: '/elder/floor/getAllFloorsWithNur', method: 'get', params: query })
}
export function getRoomBedWithNurList(id) {
  return request({ url: '/elder/room/getRoomsWithNurByFloorId/' + id, method: 'get' })
}
export function setNursing(data) {
  return request({ url: '/elder/nursingElder/setNursing', method: 'post', data })
}
