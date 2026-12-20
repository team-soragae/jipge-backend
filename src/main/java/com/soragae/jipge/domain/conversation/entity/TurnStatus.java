package com.soragae.jipge.domain.conversation.entity;

/**
 * 턴 실행 상태({@code turns.status}). 보고 없이 멈춘 턴은 INTERRUPTED로 바꾼다.
 */
public enum TurnStatus {

	RUNNING, COMPLETED, FAILED, INTERRUPTED

}
