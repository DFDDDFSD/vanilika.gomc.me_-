package ru.settlement;

public record Quest(String id, QuestType type, String target, long amount) {
}
