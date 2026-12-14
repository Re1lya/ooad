package com.cdwy.permission.vo.user;

/**
 * 批量启停人员的结果，记录本次实际改变启用状态的人员数量。
 *
 * @param changed 实际发生状态变化的人员数量
 */
public record BulkStatusVO(int changed) {}
