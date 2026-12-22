package com.mobabsorb.client;

import java.util.ArrayList;
import java.util.List;

/** Данные на стороне клиента (приходят с сервера). */
public final class ClientState {
    /** Виды поглощённых мобов (для меню F7). */
    public static volatile List<String> absorbed = new ArrayList<>();

    /** Сколько мобов поглощено всего (для способности притягивания). */
    public static volatile int total = 0;

    private ClientState() {
    }
}
