package com.techsenger.jeditermfx.ui;

import java.util.Objects;
import javafx.beans.binding.Bindings;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.control.ScrollBar;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;


public class ScrollBarMark {

    private final Rectangle rect;

    private final DoubleProperty position = new SimpleDoubleProperty();

    public ScrollBarMark(Color color) {
        rect = new Rectangle(5, 2, color);
        rect.setManaged(false);
        rect.getStyleClass().add("find-result-marker");
    }

    /**
     * Attaches the marker to the supplied layer and binds it to the scrollbar's value range.
     *
     * @param scrollBar the scrollbar that supplies the value range
     * @param markerLayer the pane that displays the marker
     */
    public void attach(ScrollBar scrollBar, StackPane markerLayer) {
        rect.widthProperty().bind(markerLayer.widthProperty());
        markerLayer.getChildren().add(rect);
        rect.layoutYProperty().bind(Bindings.createDoubleBinding(() -> {
                    double height = markerLayer.getHeight();
                    double min = scrollBar.getMin();
                    double range = scrollBar.getMax() - min;
                    double value = position.get();
                    double fraction = range > 0 && Double.isFinite(value) ? (value - min) / range : 0;
                    double centered = fraction * height - rect.getHeight() / 2;
                    return Math.max(0, Math.min(height - rect.getHeight(), centered));
                },
                position, markerLayer.heightProperty(), scrollBar.minProperty(), scrollBar.maxProperty()));
    }

    public final double getPosition() {
        return this.position.get();
    }

    public final void setPosition(double value) {
        this.position.set(value);
    }

    public final DoubleProperty positionProperty() {
        return this.position;
    }

    public void detach() {
        StackPane parent = (StackPane) rect.getParent();
        if (parent != null) {
            parent.getChildren().remove(rect);
            rect.layoutYProperty().unbind();
            rect.widthProperty().unbind();
        }
    }

    @Override
    public int hashCode() {
        int hash = 3;
        hash = 59 * hash + Objects.hashCode(positionAsInt());
        return hash;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        final ScrollBarMark other = (ScrollBarMark) obj;
        return Objects.equals(this.positionAsInt(), other.positionAsInt());
    }

    private int positionAsInt() {
        return (int) Math.round(this.position.get());
    }
}
