package net.xiaoyu.addon.admin;

import io.wifi.starrailexpress.api.RoleSkill;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.role.behavior.InheritedSkills;
import org.agmas.noellesroles.game.roles.killer.imitator.ImitatorSkillRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运行时职业名册导出 —— 回答「现在到底有多少个能复制/继承的职业」。
 *
 * <h2>为什么不能按源码数</h2>
 * 2026-11-01 实测：整合包 {@code mods} 里除 StarRailExpress 还有 {@code vanilla_override}（Mike 的
 * 原版职业修改，会替换原版角色定义）、{@code habitrain_core}（自带 12 个 {@code habitrain_core:*}
 * 角色）、{@code habi_role_port}、{@code qihai}、{@code cyanwathe} 等扩展包。
 * 线上 {@code config/starrailexpress-spawninfo.json} 里已有 214 个角色条目，
 * 而按 {@code StarRailExpress-master} 源码只能数出 174 条 / 79 个平民 —— 漏掉的部分全是
 * 别的 mod 注册的，源码里根本不存在。
 *
 * <p>所以「能复制的职业」只能按运行时 {@link TMMRoles#ROLES} 算：这里的 id、阵营、
 * 警长标记都是各 mod 注册完之后的最终结果，与门禁 {@link InheritedSkills#isInheritable} 用的是同一份数据。
 *
 * <p>只读：不注册角色、不改配置，只写一份文本报表。
 */
public final class RoleCensusDump {

    /** 统计结果，给命令回显用（不打整张表到聊天栏）。 */
    public record Stats(int total, int innocent, int nonVigilante, int withSkills,
                        int unlocked, int inheritable) {
    }

    private RoleCensusDump() {
    }

    /**
     * 把运行时名册写到 {@code file}。
     *
     * <p>列：{@code id / innocent / vigilante / killerTeam / skills / unlocked / inheritable}。
     * {@code skills} 是官方 {@link RoleSkill} 统一管线里的技能个数 —— 旧式
     * {@code AbilityHandler} 通道的角色这里会显示 0，但那只说明它没走统一管线，
     * 不代表没技能（模仿者白名单 18 个里有 12 个就是这样）。
     */
    public static Stats write(Path file) throws IOException {
        // 同一个角色可能被多个别名 id 指到（TMMRoles.registerRole 的 alias 参数），按 identifier 去重
        Map<ResourceLocation, SRERole> unique = new LinkedHashMap<>();
        for (SRERole role : TMMRoles.ROLES.values()) {
            if (role != null && role.identifier() != null) {
                unique.putIfAbsent(role.identifier(), role);
            }
        }
        List<SRERole> roles = new ArrayList<>(unique.values());
        roles.sort(Comparator.comparing(role -> role.identifier().toString()));

        int innocent = 0;
        int nonVigilante = 0;
        int withSkills = 0;
        int unlocked = 0;
        int inheritable = 0;
        List<String> pool = new ArrayList<>();
        List<String> unlockedIds = new ArrayList<>();

        StringBuilder sb = new StringBuilder(8 * 1024);
        sb.append("# xiaoyu 运行时职业名册（自动生成，勿手改）\n");
        sb.append("# 列：id\\tinnocent\\tvigilante\\tkillerTeam\\tskills\\tunlocked\\tinheritable\n");

        for (SRERole role : roles) {
            ResourceLocation id = role.identifier();
            int skills = RoleSkill.getDefinitions(role).size();
            boolean unlock = InheritedSkills.isUnlockable(id);
            boolean inherit = InheritedSkills.isInheritable(role);
            if (role.isInnocent()) {
                innocent++;
                if (!role.isVigilanteTeam()) {
                    nonVigilante++;
                }
            }
            if (skills > 0) {
                withSkills++;
            }
            if (unlock) {
                unlocked++;
                unlockedIds.add(id.toString());
            }
            if (inherit) {
                inheritable++;
                pool.add(id.toString());
            }
            sb.append(id)
                    .append('\t').append(role.isInnocent() ? 1 : 0)
                    .append('\t').append(role.isVigilanteTeam() ? 1 : 0)
                    .append('\t').append(role.isKillerTeam() ? 1 : 0)
                    .append('\t').append(skills)
                    .append('\t').append(unlock ? 1 : 0)
                    .append('\t').append(inherit ? 1 : 0)
                    .append('\n');
        }

        // 尾部两块清单：一是「能被复制/继承的池子」，二是「门禁已实现但当前不可复制」的
        // （通常是警长、或阵营不是好人 —— 用户 2026-11-01 定案：只给平民，不含警长）
        sb.append("\n# POOL（平民且非警长、门禁已实现）=").append(inheritable).append('\n');
        for (String id : pool) {
            sb.append(id).append('\n');
        }
        sb.append("\n# UNLOCKED_BUT_EXCLUDED（门禁有实现，但阵营/警长不满足）=")
                .append(unlocked - inheritable).append('\n');
        for (String id : unlockedIds) {
            if (!pool.contains(id)) {
                sb.append(id).append('\n');
            }
        }
        sb.append("\n# 统计 = total ").append(roles.size())
                .append(" / innocent ").append(innocent)
                .append(" / innocent&!vigilante ").append(nonVigilante)
                .append(" / withRoleSkill ").append(withSkills)
                .append(" / unlocked ").append(unlocked)
                .append(" / inheritable ").append(inheritable)
                .append('\n');

        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return new Stats(roles.size(), innocent, nonVigilante, withSkills, unlocked, inheritable);
    }

    /** 门禁是否来自模仿者白名单（给报表读的人看的第二列判断依据）。 */
    public static boolean fromImitatorWhitelist(ResourceLocation id) {
        return ImitatorSkillRegistry.isImitatable(id);
    }
}
