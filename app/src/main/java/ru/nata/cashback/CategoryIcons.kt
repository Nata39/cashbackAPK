package ru.nata.cashback

import androidx.annotation.DrawableRes
import ru.nata.cashback.core.CategoryIcon

/** Original outline icons; the same color and stroke are used across all categories. */
internal object CategoryIcons {
    @DrawableRes fun drawable(icon: CategoryIcon): Int = when (icon) {
        CategoryIcon.FUEL -> R.drawable.category_fuel
        CategoryIcon.PHARMACY -> R.drawable.category_pharmacy
        CategoryIcon.SERVICES -> R.drawable.category_services
        CategoryIcon.CARD -> R.drawable.category_card
        CategoryIcon.GROCERIES -> R.drawable.category_groceries
        CategoryIcon.BUS -> R.drawable.category_bus
        CategoryIcon.ENTERTAINMENT -> R.drawable.category_entertainment
        CategoryIcon.HOME -> R.drawable.category_home
        CategoryIcon.BOOK -> R.drawable.category_book
        CategoryIcon.BEAUTY -> R.drawable.category_beauty
        CategoryIcon.MEDICAL -> R.drawable.category_medical
        CategoryIcon.CLOTHING -> R.drawable.category_clothing
        CategoryIcon.RESTAURANT -> R.drawable.category_restaurant
        CategoryIcon.SALON -> R.drawable.category_salon
        CategoryIcon.SPORTS -> R.drawable.category_sports
        CategoryIcon.TAXI -> R.drawable.category_taxi
        CategoryIcon.ELECTRONICS -> R.drawable.category_electronics
        CategoryIcon.FITNESS -> R.drawable.category_fitness
        CategoryIcon.FASTFOOD -> R.drawable.category_fastfood
        CategoryIcon.ART -> R.drawable.category_art
        CategoryIcon.CAR -> R.drawable.category_car
        CategoryIcon.TRAIN -> R.drawable.category_train
        CategoryIcon.CHILDREN -> R.drawable.category_children
        CategoryIcon.PETS -> R.drawable.category_pets
        CategoryIcon.FLOWERS -> R.drawable.category_flowers
        CategoryIcon.CAMERA -> R.drawable.category_camera
        CategoryIcon.SHOPPING -> R.drawable.category_shopping
        CategoryIcon.UTILITIES -> R.drawable.category_utilities
        CategoryIcon.EDUCATION -> R.drawable.category_education
        CategoryIcon.THEATER -> R.drawable.category_theater
        CategoryIcon.JEWELRY -> R.drawable.category_jewelry
        CategoryIcon.GIFT -> R.drawable.category_gift
        CategoryIcon.CATEGORY -> R.drawable.category_tag
    }
}
