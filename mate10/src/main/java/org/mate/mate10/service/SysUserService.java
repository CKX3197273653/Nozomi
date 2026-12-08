package org.mate.mate10.service;

import com.baomidou.mybatisplus.extension.service.IService;
import org.mate.mate10.entity.SysUser;

public interface SysUserService extends IService<SysUser> {
    SysUser login(String username,String password);

    // 按"人能说出来的标识"查用户：管理接口不该要求调用方知道数据库主键
    SysUser getByUsername(String username);

    // 按用户名【或邮箱】查：登录节流要用它把"同一账号的多种写法"归一到一个桶
    SysUser getByLogin(String usernameOrEmail);

    SysUser getByEmpNo(String empNo);

    // 新增/更新用户：失败用异常表达（400 参数 / 404 不存在 / 409 冲突），
    // 不再用 boolean —— boolean 装不下三种原因，调用方只能给一句模糊文案
    void addUser(SysUser sysUser);

    void updateUser(SysUser sysUser);

    void updatePassword(Long userId, String oldPassword, String newPassword);

    boolean disableUser(Long userId);

    boolean enableUser(Long userId);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    boolean updateUsername(Long userId, String username);
    boolean existsByPhone(String phone);

    Long registerByRoster(SysUser user, String empNo);

    boolean resetPassword(Long userId,String newPassword);

    boolean updateRole(Long userId,Integer newRole);

}
