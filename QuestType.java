package ru.settlement;

public enum QuestType {
    /** Сломать блоки. target = название материала (OAK_LOG) */
    BREAK,
    /** Убить мобов. target = тип моба (ZOMBIE) */
    KILL,
    /** Сдать предметы из инвентаря. target = материал (DIAMOND) */
    DELIVER,
    /** Внести деньги. target не нужен */
    PAY
}
