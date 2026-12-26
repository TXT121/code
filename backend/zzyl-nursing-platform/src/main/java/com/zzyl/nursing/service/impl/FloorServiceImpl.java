package com.zzyl.nursing.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.zzyl.nursing.domain.Floor;
import com.zzyl.nursing.domain.Room;
import com.zzyl.nursing.mapper.FloorMapper;
import com.zzyl.nursing.mapper.RoomMapper;
import com.zzyl.nursing.service.IFloorService;
import com.zzyl.nursing.vo.FloorVo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 楼层Service业务层处理
 * 
 * @author ruoyi
 * @date 2024-04-26
 */
@Service
public class FloorServiceImpl extends ServiceImpl<FloorMapper, Floor> implements IFloorService
{
    @Autowired
    private FloorMapper floorMapper;

    @Autowired
    private RoomMapper roomMapper;

    /**
     * 查询楼层
     * 
     * @param id 楼层主键
     * @return 楼层
     */
    @Override
    public Floor selectFloorById(Long id)
    {
        return getById(id);
    }

    /**
     * 新增楼层
     * 
     * @param floor 楼层
     * @return 结果
     */
    @Override
    public int insertFloor(Floor floor)
    {
        return save(floor) ? 1 : 0;
    }

    /**
     * 修改楼层
     * 
     * @param floor 楼层
     * @return 结果
     */
    @Override
    public int updateFloor(Floor floor)
    {
        return updateById(floor) ? 1 : 0;
    }

    /**
     * 批量删除楼层
     * 
     * @param ids 需要删除的楼层主键
     * @return 结果
     */
    @Override
    public int deleteFloorByIds(Long[] ids)
    {
        return removeByIds(Arrays.asList(ids)) ? 1 : 0;
    }

    /**
     * 删除楼层信息
     * 
     * @param id 楼层主键
     * @return 结果
     */
    @Override
    public int deleteFloorById(Long id)
    {
        return removeById(id) ? 1 : 0;
    }

    @Override
    public List<FloorVo> getAllFloorsWithDevice() {
        return floorMapper.getAllFloorsWithDevice();
    }

    /**
     * 获取楼栋-房间点位树形结构
     */
    @Override
    public List<Map<String, Object>> getFloorRoomTree() {
        List<Floor> floors = list(Wrappers.<Floor>lambdaQuery().orderByAsc(Floor::getCode, Floor::getId));
        List<Room> rooms = roomMapper.selectList(Wrappers.<Room>lambdaQuery().orderByAsc(Room::getSort, Room::getId));
        Map<Long, List<Room>> roomGroup = rooms.stream()
                .filter(r -> r.getFloorId() != null)
                .collect(Collectors.groupingBy(Room::getFloorId));

        List<Map<String, Object>> tree = new ArrayList<>();
        for (Floor floor : floors) {
            Map<String, Object> fNode = new LinkedHashMap<>();
            fNode.put("value", floor.getId());
            fNode.put("label", floor.getName());
            fNode.put("type", "floor");

            List<Map<String, Object>> children = new ArrayList<>();
            for (Room room : roomGroup.getOrDefault(floor.getId(), List.of())) {
                Map<String, Object> rNode = new LinkedHashMap<>();
                rNode.put("value", room.getId());
                String scene = room.getTypeName() != null && !room.getTypeName().isBlank() ? " (" + room.getTypeName() + ")" : "";
                rNode.put("label", room.getCode() + scene);
                rNode.put("code", room.getCode());
                rNode.put("typeName", room.getTypeName());
                rNode.put("type", "room");
                children.add(rNode);
            }
            fNode.put("children", children);
            tree.add(fNode);
        }
        return tree;
    }
}
