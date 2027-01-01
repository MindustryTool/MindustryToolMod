package solim.graphics;

import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.scene.style.Drawable;
import arc.scene.style.NinePatchDrawable;
import arc.util.Nullable;
import java.util.ArrayList;
import java.util.List;
import solim.core.Disposable;
import solim.core.DisposableOwner;
import solim.core.OwnershipContext;
import solim.reactive.Effect;
import solim.reactive.Readable;

public class RoundedDrawable implements Drawable, DisposableOwner {

    private int radius;
    private float stroke;
    private Color fillColor = Color.clear.cpy();
    private Color borderColor = Color.clear.cpy();

    private @Nullable Drawable baseDrawable;
    private @Nullable NinePatchDrawable fillPatch;
    private @Nullable NinePatchDrawable borderPatch;

    private float leftWidth;
    private float rightWidth;
    private float topHeight;
    private float bottomHeight;
    private float minWidth;
    private float minHeight;

    private boolean disposed = false;

    private final List<Disposable> bindings = new ArrayList<>();

    @Override
    public void adopt(Disposable resource) {
        if (resource != null && !disposed) {
            bindings.add(resource);
        }
    }

    public RoundedDrawable(int radius) {
        this(radius, Color.clear);
    }

    public RoundedDrawable(int radius, Color fillColor) {
        this(radius, fillColor, 0f, Color.clear);
    }

    public RoundedDrawable(int radius, Color fillColor, float stroke, Color borderColor) {
        this.radius = Math.max(1, radius);
        if (fillColor != null) {
            this.fillColor.set(fillColor);
        }
        this.stroke = Math.max(0f, stroke);
        if (borderColor != null) {
            this.borderColor.set(borderColor);
        }
        updatePatches();
    }

    public static RoundedDrawable of(int radius, Color fillColor) {
        return new RoundedDrawable(radius, fillColor);
    }

    public static RoundedDrawable of(int radius, Color fillColor, float stroke, Color borderColor) {
        return new RoundedDrawable(radius, fillColor, stroke, borderColor);
    }

    public @Nullable Drawable getBaseDrawable() {
        return baseDrawable;
    }

    public RoundedDrawable baseDrawable(@Nullable Drawable drawable) {
        this.baseDrawable = drawable;
        return this;
    }

    public int getRadius() {
        return radius;
    }

    public RoundedDrawable radius(int radius) {
        this.radius = Math.max(1, radius);
        updatePatches();
        return this;
    }

    public RoundedDrawable radius(Readable<Integer> radiusSignal) {
        if (radiusSignal != null) {
            OwnershipContext.push(this);
            try {
                Effect.of(() -> {
                Integer r = radiusSignal.get();
                if (r != null) {
                    radius(r);
                }
                });
            } finally {
                OwnershipContext.pop();
            }
        }
        return this;
    }

    public Color getFillColor() {
        return fillColor;
    }

    public RoundedDrawable fillColor(Color color) {
        if (color != null) {
            this.fillColor.set(color);
        }
        return this;
    }

    public RoundedDrawable fillColor(Readable<Color> colorSignal) {
        if (colorSignal != null) {
            OwnershipContext.push(this);
            try {
                Effect.of(() -> {
                Color c = colorSignal.get();
                if (c != null) {
                    fillColor(c);
                }
                });
            } finally {
                OwnershipContext.pop();
            }
        }
        return this;
    }

    public float getStroke() {
        return stroke;
    }

    public Color getBorderColor() {
        return borderColor;
    }

    public RoundedDrawable border(float stroke, Color color) {
        this.stroke = Math.max(0f, stroke);
        if (color != null) {
            this.borderColor.set(color);
        }
        updatePatches();
        return this;
    }

    public RoundedDrawable border(float stroke, Readable<Color> colorSignal) {
        this.stroke = Math.max(0f, stroke);
        updatePatches();
        if (colorSignal != null) {
            OwnershipContext.push(this);
            try {
                Effect.of(() -> {
                Color c = colorSignal.get();
                if (c != null) {
                    this.borderColor.set(c);
                }
                });
            } finally {
                OwnershipContext.pop();
            }
        }
        return this;
    }

    public RoundedDrawable border(Readable<Float> strokeSignal, Readable<Color> colorSignal) {
        if (strokeSignal != null) {
            OwnershipContext.push(this);
            try {
                Effect.of(() -> {
                Float s = strokeSignal.get();
                if (s != null) {
                    this.stroke = Math.max(0f, s);
                    updatePatches();
                }
                });
            } finally {
                OwnershipContext.pop();
            }
        }
        if (colorSignal != null) {
            OwnershipContext.push(this);
            try {
                Effect.of(() -> {
                Color c = colorSignal.get();
                if (c != null) {
                    this.borderColor.set(c);
                }
                });
            } finally {
                OwnershipContext.pop();
            }
        }
        return this;
    }

    private void updatePatches() {
        this.fillPatch = RoundedCache.getSolid(radius);
        if (stroke > 0f) {
            this.borderPatch = RoundedCache.getBorder(radius, stroke);
        } else {
            this.borderPatch = null;
        }

        this.minWidth = 2f * radius + 1f;
        this.minHeight = 2f * radius + 1f;
    }

    private int computeClampedRadius(float width, float height) {
        int maxRadius = (int) ((Math.min(width, height) - 1f) / 2f);
        return Math.min(radius, Math.max(1, maxRadius));
    }

    @Override
    public void draw(float x, float y, float width, float height) {
        Color current = Draw.getColor();
        float r = current.r;
        float g = current.g;
        float b = current.b;
        float a = current.a;

        if (baseDrawable != null) {
            baseDrawable.draw(x, y, width, height);
        }

        int effective = computeClampedRadius(width, height);

        if (fillPatch != null && fillColor.a > 0.001f) {
            Draw.color(r * fillColor.r, g * fillColor.g, b * fillColor.b, a * fillColor.a);
            if (effective != radius) {
                RoundedCache.getSolid(effective).draw(x, y, width, height);
            } else {
                fillPatch.draw(x, y, width, height);
            }
        }

        if (borderPatch != null && stroke > 0f && borderColor.a > 0.001f) {
            Draw.color(r * borderColor.r, g * borderColor.g, b * borderColor.b, a * borderColor.a);
            if (effective != radius) {
                RoundedCache.getBorder(effective, stroke).draw(x, y, width, height);
            } else {
                borderPatch.draw(x, y, width, height);
            }
        }

        Draw.color(r, g, b, a);
    }

    @Override
    public void draw(float x, float y, float originX, float originY, float width, float height, float scaleX,
            float scaleY, float rotation) {
        Color current = Draw.getColor();
        float r = current.r;
        float g = current.g;
        float b = current.b;
        float a = current.a;

        if (baseDrawable != null) {
            baseDrawable.draw(x, y, originX, originY, width, height, scaleX, scaleY, rotation);
        }

        int effective = computeClampedRadius(width, height);

        if (fillPatch != null && fillColor.a > 0.001f) {
            Draw.color(r * fillColor.r, g * fillColor.g, b * fillColor.b, a * fillColor.a);
            if (effective != radius) {
                RoundedCache.getSolid(effective).draw(x, y, originX, originY, width, height, scaleX, scaleY, rotation);
            } else {
                fillPatch.draw(x, y, originX, originY, width, height, scaleX, scaleY, rotation);
            }
        }

        if (borderPatch != null && stroke > 0f && borderColor.a > 0.001f) {
            Draw.color(r * borderColor.r, g * borderColor.g, b * borderColor.b, a * borderColor.a);
            if (effective != radius) {
                RoundedCache.getBorder(effective, stroke).draw(x, y, originX, originY, width, height, scaleX, scaleY,
                        rotation);
            } else {
                borderPatch.draw(x, y, originX, originY, width, height, scaleX, scaleY, rotation);
            }
        }

        Draw.color(r, g, b, a);
    }

    @Override
    public float getLeftWidth() {
        return leftWidth;
    }

    @Override
    public void setLeftWidth(float leftWidth) {
        this.leftWidth = leftWidth;
    }

    @Override
    public float getRightWidth() {
        return rightWidth;
    }

    @Override
    public void setRightWidth(float rightWidth) {
        this.rightWidth = rightWidth;
    }

    @Override
    public float getTopHeight() {
        return topHeight;
    }

    @Override
    public void setTopHeight(float topHeight) {
        this.topHeight = topHeight;
    }

    @Override
    public float getBottomHeight() {
        return bottomHeight;
    }

    @Override
    public void setBottomHeight(float bottomHeight) {
        this.bottomHeight = bottomHeight;
    }

    @Override
    public float getMinWidth() {
        return minWidth;
    }

    @Override
    public void setMinWidth(float minWidth) {
        this.minWidth = minWidth;
    }

    @Override
    public float getMinHeight() {
        return minHeight;
    }

    @Override
    public void setMinHeight(float minHeight) {
        this.minHeight = minHeight;
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        for (int i = bindings.size() - 1; i >= 0; i--) {
            bindings.get(i).dispose();
        }
        bindings.clear();
    }

    @Override
    public boolean isDisposed() {
        return disposed;
    }
}