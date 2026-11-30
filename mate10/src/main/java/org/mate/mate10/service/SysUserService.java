package org.mate.mate10.service;

import com.baomidou.mybatisplus.extension.service.IService;
import org.mate.mate10.entity.SysUser;

public interface SysUserService extends IService<SysUser> {
    SysUser login(String username,String password);

    // 按"人能说出来的标识"查用户：管理接口不该要求调用方知道数据库主键
    SysUser getByUsername(String username);

    SysUser getByEmpNo(String empNo);

    boolean addUser(SysUser sysUser);

    boolean updateUser(SysUser sysUser);

    void updatePassword(Long userId, String oldPassword, String newPassword);

    boolean disableUser(Long userId);

    boolean enableUser(Long userId);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean updateUsername(Long userId, String username);
    boolean existsByPhone(String phone);

    boolean existsByNickname(String nickname);

    Long registerByRoster(SysUser user, String empNo);

    boolean resetPassword(Long userId,String newPassword);

    boolean updateRole(Long userId,Integer newRole);

}
