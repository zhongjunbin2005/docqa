package com.docqa.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.docqa.model.User;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<User> {
}
