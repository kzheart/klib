package me.kzheart.klib.ui

/** 菜单会话结束的原因；`OPEN_CANCELLED` 表示开窗被其他插件取消，属于正常结果。 */
enum class CloseReason { PLAYER, REPLACED, SCOPE_CLOSED, PLUGIN_DISABLED, RENDER_FAILED, OPEN_CANCELLED }
