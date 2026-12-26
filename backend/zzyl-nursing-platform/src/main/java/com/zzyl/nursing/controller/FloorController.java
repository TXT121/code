package com.zzyl.nursing.controller;

import com.zzyl.common.annotation.Log;
import com.zzyl.common.core.controller.BaseController;
import com.zzyl.common.core.domain.AjaxResult;
import com.zzyl.common.core.domain.R;
import com.zzyl.common.enums.BusinessType;
import com.zzyl.nursing.domain.Floor;
import com.zzyl.nursing.service.IFloorService;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 楼层Controller
 * 
 * @author ruoyi
 * @date 2024-04-26
 */
@RestController
@RequestMapping("/elder/floor")
@Tag(name = "楼层相关接口")
public class FloorController extends BaseController
{
    @Autowired
    private IFloorService floorService;

    /**
     * 查询楼层列表
     */
    @PreAuthorize("@ss.hasPermi('elder:floor:list')")
    @GetMapping("/list")
    @Operation(summary = "查询所有楼层列表")
    public R<List<Floor>> list()
    {
        List<Floor> list = floorService.list();
        return R.ok(list);
    }

    /**
     * 获取楼层详细信息
     */
    @PreAuthorize("@ss.hasPermi('elder:floor:query')")
    @GetMapping(value = "/{id}")
    @Operation(summary = "获取楼层详细信息")
    public R<Floor> getInfo(@Parameter(description = "楼层ID", required = true) @PathVariable("id") Long id)
    {
        return R.ok(floorService.selectFloorById(id));
    }

    /**
     * 新增楼层
     */
    @PreAuthorize("@ss.hasPermi('elder:floor:add')")
    @Log(title = "楼层", businessType = BusinessType.INSERT)
    @PostMapping
    @Operation(summary = "新增楼层")
    public AjaxResult add(@Parameter(description = "楼层信息", required = true)  @RequestBody Floor floor)
    {
        return toAjax(floorService.insertFloor(floor));
    }

    /**
     * 修改楼层
     */
    @Operation(summary = "修改楼层")
    @PreAuthorize("@ss.hasPermi('elder:floor:edit')")
    @Log(title = "楼层", businessType = BusinessType.UPDATE)
    @PutMapping
    public AjaxResult edit(@Parameter(description = "楼层信息", required = true) @RequestBody Floor floor)
    {
        return toAjax(floorService.updateFloor(floor));
    }

    /**
     * 删除楼层
     */
    @Operation(summary = "删除楼层")
    @PreAuthorize("@ss.hasPermi('elder:floor:remove')")
    @Log(title = "楼层", businessType = BusinessType.DELETE)
	@DeleteMapping("/{ids}")
    public AjaxResult remove(@Parameter(description = "楼层ID", required = true) @PathVariable Long[] ids)
    {
        return toAjax(floorService.deleteFloorByIds(ids));
    }

    @GetMapping("/getAllFloorsWithDevice")
    @Operation(summary = "获取包含智能设备的楼层")
    public AjaxResult getAllFloorsWithDevice(){
        return success(floorService.getAllFloorsWithDevice());
    }

    @GetMapping("/tree")
    @Operation(summary = "获取楼栋与监测房间树形点位")
    public R<List<Map<String, Object>>> getFloorRoomTree() {
        return R.ok(floorService.getFloorRoomTree());
    }
}
