package com.zzyl.nursing.controller;

import com.zzyl.common.annotation.Log;
import com.zzyl.common.core.controller.BaseController;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.common.core.domain.R;
import com.zzyl.common.core.page.TableDataInfo;
import com.zzyl.common.enums.BusinessType;
import com.zzyl.nursing.domain.Room;
import com.zzyl.nursing.service.IRoomService;
import com.zzyl.nursing.vo.RoomVo;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 房间Controller
 * 
 * @author ruoyi
 * @date 2024-04-26
 */
@RestController
@RequestMapping("/elder/room")
@Tag(name = "房间相关接口")
public class RoomController extends BaseController
{
    @Autowired
    private IRoomService roomService;

    @GetMapping("/getRoomsByFloorId/{floorId}")
    @Operation(summary = "获取所有房间（入住配置）")
    public R<List<RoomVo>> getRoomsByFloorId(@Parameter(description = "楼层ID", required = true)  @PathVariable Long floorId) {
        List<RoomVo> list = roomService.getRoomsByFloorId(floorId);
        return R.ok(list);
    }
    /**
     * 查询房间列表
     */
    @PreAuthorize("@ss.hasPermi('elder:room:list')")
    @GetMapping("/list")
    @Operation(summary = "查询房间列表")
    public TableDataInfo list(@Parameter(description = "房间信息", required = true)  Room room)
    {
        startPage();
        List<Room> list = roomService.selectRoomList(room);
        return getDataTable(list);
    }

    /**
     * 获取房间详细信息
     */
    @PreAuthorize("@ss.hasPermi('elder:room:query')")
    @GetMapping(value = "/{id}")
    @Operation(summary = "获取房间详细信息")
    public R<Room> getInfo(@Parameter(description = "房间ID", required = true)  @PathVariable("id") Long id)
    {
        return R.ok(roomService.selectRoomById(id));
    }

    /**
     * 新增房间
     */
    @PreAuthorize("@ss.hasPermi('elder:room:add')")
    @Log(title = "房间", businessType = BusinessType.INSERT)
    @PostMapping
    @Operation(summary = "新增房间")
    public AjaxResult add(@Parameter(description = "房间信息", required = true)  @RequestBody Room room)
    {
        return toAjax(roomService.insertRoom(room));
    }

    /**
     * 修改房间
     */
    @Operation(summary = "修改房间")
    @PreAuthorize("@ss.hasPermi('elder:room:edit')")
    @Log(title = "房间", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@Parameter(description = "房间信息", required = true)  @RequestBody Room room)
    {
        return toAjax(roomService.updateRoom(room));
    }

    /**
     * 删除房间
     */
    @Operation(summary = "删除房间")
    @PreAuthorize("@ss.hasPermi('elder:room:remove')")
    @Log(title = "房间", businessType = BusinessType.DELETE)
	@DeleteMapping("/{ids}")
    public AjaxResult remove(@Parameter(description = "房间ID数组", required = true)  @PathVariable Long[] ids)
    {
        return toAjax(roomService.deleteRoomByIds(ids));
    }

    @GetMapping("/one/{id}")
    public R<RoomVo> getRoomById(@PathVariable Long id){
        return R.ok(roomService.getRoomById(id));
    }

    @GetMapping("/getRoomsWithDeviceByFloorId/{floorId}")
    public AjaxResult getRoomsWithDeviceByFloorId(@PathVariable Long floorId){
        return AjaxResult.success(roomService.getRoomsWithDeviceByFloorId(floorId));
    }
}
