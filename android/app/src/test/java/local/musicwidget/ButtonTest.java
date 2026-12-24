package local.musicwidget;

import static local.musicwidget.MediaListener.NEXT;
import static local.musicwidget.MediaListener.PREVIOUS;
import static local.musicwidget.MediaListener.TOGGLE;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ButtonTest {
    private static void check(String[] titles, int[] compact, int previous, int toggle, int next) {
        assertEquals(previous, MediaListener.button(titles, compact, PREVIOUS));
        assertEquals(toggle, MediaListener.button(titles, compact, TOGGLE));
        assertEquals(next, MediaListener.button(titles, compact, NEXT));
    }

    @Test public void byName() {
        check(new String[] {"Ajouter à une liste de lecture", "Élément précédent", "Pause", "Élément suivant"}, null, 1, 2, 3);
        check(new String[] {"Seek to previous item", "Play", "Seek to next item"}, null, 0, 1, 2);
    }

    @Test public void byPlaceInAnotherLanguage() {
        check(new String[] {"星", "前へ", "一時停止", "次へ"}, new int[] {1, 2, 3}, 1, 2, 3);
        check(new String[] {"前へ", "一時停止", "次へ"}, null, 0, 1, 2);
        check(new String[] {"null", "null"}, null, -1, -1, -1);
    }
}
