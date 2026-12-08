package org.mate.mate10.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;
import org.mate.mate10.entity.SysEmployee;

import java.util.List;

public interface SysEmployeeMapper extends BaseMapper<SysEmployee> {

    //先改后查,防并发请求同时收到registered = 0
    //不要新增「只 SET user_id 不写 registered/register_time」的方法：
    //   那样会让名册出现「user_id 有值但 registered=0 或 register_time 为真历史值」的错位，
    @Update("""
            UPDATE sys_employee
               SET registered = 1, user_id = #{userId}, register_time = NOW()
             WHERE emp_no = #{empNo} AND registered = 0
            """)
    int occupy(@Param("empNo") String empNo, @Param("userId") Long userId);

    @Insert("""
        <script>
        INSERT IGNORE INTO sys_employee (emp_no, name, department)
        VALUES
        <foreach collection="list" item="e" separator=",">
            (#{e.empNo}, #{e.name}, #{e.department})
        </foreach>
        </script>
        """)
    int insertIgnoreBatch(@Param("list") List<SysEmployee> list);

    @Update("""
        UPDATE sys_employee
           SET registered = 0, user_id = NULL, register_time = NULL
         WHERE emp_no = #{empNo} AND registered = 1
        """)
    int release(@Param("empNo") String empNo);


}
