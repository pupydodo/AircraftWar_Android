package edu.hitsz.Props;

import edu.hitsz.application.Sprite;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.observer.Subject;
import edu.hitsz.observer.Observer;
import java.util.List;
import java.util.ArrayList;

public class FreezeProp extends AbstractProp implements Subject {

    private final List<Observer> observers = new ArrayList<>();

    public FreezeProp(int locationX, int locationY, int speedX, int speedY) {
        super(Sprite.PROP_FREEZE, locationX, locationY, speedX, speedY);
    }

    @Override
    public void activate(HeroAircraft heroAircraft) {
        notifyObservers();
    }

    @Override
    public void addObserver(Observer observer) {
        observers.add(observer);
    }

    @Override
    public void removeObserver(Observer observer) {
        observers.remove(observer);
    }

    @Override
    public void notifyObservers() {
        for (Observer observer : observers) {
            observer.update("Freeze");
        }
    }
}
