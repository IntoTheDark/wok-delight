package kitchen;

import net.minecraft.util.Mth;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Server-owned, persistent three-stir / one-toss / three-stir sequence. */
public final class WokSteps {
    public static final int STIRS_BEFORE = 3;
    public static final int STIRS_AFTER = 3;
    public static final int TOSS_AT = STIRS_BEFORE;
    public static final int TOTAL = STIRS_BEFORE + 1 + STIRS_AFTER;


    private int step;
    private String recipe = "";


    public static boolean forWok(net.minecraft.resources.Identifier id){
        return id.getNamespace().equals("wok_delight") || id.getPath().startsWith("wok/");
    }

    /** No prompt, spatula, or handle. Never highlight a finished batch. */
    public static int highlight(int step){
        if(step<0 || step>=TOTAL)return 0;
        return step==TOSS_AT?2:1;
    }

    public int step() {
        return step;
    }

    public String recipe() {
        return recipe;
    }

    public boolean awaitingToss() {
        return step == TOSS_AT;
    }

    public boolean isComplete() {
        return step >= TOTAL;
    }

    /** Resets on an emptied pot, a finished meal, or a different recipe, not merely on a larger batch. */
    public boolean syncRecipe(String id, boolean hasIngredients, boolean mealReady) {
        String safe = id == null ? "" : id;
        if (mealReady || !hasIngredients) {
            if (step == 0 && recipe.equals(safe)) return false;
            step = 0;
            recipe = safe;

            return true;
        }
        if (!recipe.equals(safe)) {
            recipe = safe;
            step = 0;

            return true;
        }
        return false;
    }

    /** Directly editing a visible slot starts its manual sequence over. */
    public boolean resetProgress() {
        if(step==0)return false;
        step = 0;

        return true;
    }

    /** One physical press can produce at most one release, regardless of targets. */
    public static final class Sweep {
        private int started=-1;
        private float span;
        private boolean contact;
        public void begin(int stage){started=stage;span=0;contact=false;}
        public void sample(float distance,boolean touched){
            if(started<0 || !Float.isFinite(distance))return;
            span=Math.max(span,distance);
            contact|=touched;
        }
        public int end(int current){
            int before=started;
            started=-1;
            return before==current && highlight(current)==1 && contact && span>=.63F ? before : -1;
        }
    }

    public boolean release(int expected){
        if(expected!=step || awaitingToss() || isComplete())return false;
        step++;
        return true;
    }

    public boolean toss(long now) {
        if (!awaitingToss()) return false;
        step++;

        return true;
    }

    public void save(ValueOutput output) {
        output.putInt("WokStep", step);
        output.putString("WokStepRecipe", recipe);
    }

    public void load(ValueInput input) {
        step = Math.clamp(input.getIntOr("WokStep", 0), 0, TOTAL);
        recipe = input.getStringOr("WokStepRecipe", "");

    }

}
