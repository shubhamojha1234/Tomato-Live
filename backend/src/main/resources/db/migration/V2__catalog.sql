insert into users(id,name,email,password_hash,role) values('kitchen-01','Meghana Foods','restaurant@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-01','Biryani, Andhra, North Indian','biryani',4.7,22);
insert into restaurant_addresses values('kitchen-01','Residency Road, Bengaluru',12.97160,77.60260);
insert into menu_categories values('kitchen-01-m','kitchen-01','Bestsellers'),('kitchen-01-s','kitchen-01','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-01-0','kitchen-01-m','Chicken Dum Biryani','Slow-cooked basmati, saffron, tender chicken and a side of raita.',299,'biryani',false),
('kitchen-01-1','kitchen-01-m','Paneer Biryani','Spiced paneer, mint and fragrant long-grain rice.',249,'biryani',true),
('kitchen-01-2','kitchen-01-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-01-3','kitchen-01-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-02','Burger Theory','kitchen-02@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-02','Burgers, American, Fast Food','burger',4.5,16);
insert into restaurant_addresses values('kitchen-02','Church Street, Bengaluru',12.97833,77.59892);
insert into menu_categories values('kitchen-02-m','kitchen-02','Bestsellers'),('kitchen-02-s','kitchen-02','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-02-0','kitchen-02-m','Classic Chicken Burger','Crispy chicken, lettuce, house mayo and a toasted brioche bun.',219,'burger',false),
('kitchen-02-1','kitchen-02-m','Spicy Veg Burger','Crunchy potato patty, pickles and chilli relish.',169,'burger',true),
('kitchen-02-2','kitchen-02-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-02-3','kitchen-02-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-03','Oven Story Pizza','kitchen-03@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-03','Pizza, Italian, Cheesy Bites','pizza',4.6,23);
insert into restaurant_addresses values('kitchen-03','Indiranagar, Bengaluru',12.97887,77.59127);
insert into menu_categories values('kitchen-03-m','kitchen-03','Bestsellers'),('kitchen-03-s','kitchen-03','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-03-0','kitchen-03-m','Margherita Pizza','Fresh mozzarella, San Marzano tomatoes and torn basil.',289,'pizza',true),
('kitchen-03-1','kitchen-03-m','Chicken Pepperoni Pizza','Wood-fired crust with chicken pepperoni and melted mozzarella.',379,'pizza',false),
('kitchen-03-2','kitchen-03-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-03-3','kitchen-03-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-04','The Noodle House','kitchen-04@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-04','Chinese, Asian, Thai','noodles',4.4,19);
insert into restaurant_addresses values('kitchen-04','Richmond Town, Bengaluru',12.97273,77.58668);
insert into menu_categories values('kitchen-04-m','kitchen-04','Bestsellers'),('kitchen-04-s','kitchen-04','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-04-0','kitchen-04-m','Veg Hakka Noodles','Wok-tossed noodles with crunchy vegetables and spring onion.',189,'noodles',true),
('kitchen-04-1','kitchen-04-m','Chilli Chicken Noodles','Garlic chicken, peppers and a smoky chilli sauce.',239,'noodles',false),
('kitchen-04-2','kitchen-04-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-04-3','kitchen-04-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-05','Dosa District','kitchen-05@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-05','South Indian, Breakfast','dosa',4.8,15);
insert into restaurant_addresses values('kitchen-05','MG Road, Bengaluru',12.96555,77.58937);
insert into menu_categories values('kitchen-05-m','kitchen-05','Bestsellers'),('kitchen-05-s','kitchen-05','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-05-0','kitchen-05-m','Masala Dosa','Golden rice crêpe with potato filling, coconut chutney and sambar.',149,'dosa',true),
('kitchen-05-1','kitchen-05-m','Ghee Roast Dosa','Crisp fermented dosa roasted in ghee.',129,'dosa',true),
('kitchen-05-2','kitchen-05-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-05-3','kitchen-05-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-06','Sweet Truth','kitchen-06@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-06','Desserts, Bakery, Cakes','cake',4.5,17);
insert into restaurant_addresses values('kitchen-06','Koramangala, Bengaluru',12.96393,77.59687);
insert into menu_categories values('kitchen-06-m','kitchen-06','Bestsellers'),('kitchen-06-s','kitchen-06','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-06-0','kitchen-06-m','Chocolate Truffle Cake','Dark chocolate ganache layered over soft cocoa sponge.',169,'cake',true),
('kitchen-06-1','kitchen-06-m','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-06-2','kitchen-06-s','Cappuccino','House espresso with a thick layer of milk foam.',159,'coffee',true),
('kitchen-06-3','kitchen-06-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-07','Punjab Grill','kitchen-07@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-07','North Indian, Curries, Tandoor','curry',4.6,25);
insert into restaurant_addresses values('kitchen-07','Lavelle Road, Bengaluru',12.96936,77.60228);
insert into menu_categories values('kitchen-07-m','kitchen-07','Bestsellers'),('kitchen-07-s','kitchen-07','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-07-0','kitchen-07-m','Butter Chicken','Charred chicken in a creamy tomato and fenugreek gravy.',329,'curry',false),
('kitchen-07-1','kitchen-07-m','Paneer Butter Masala','Soft cottage cheese in a smooth cashew gravy.',279,'curry',true),
('kitchen-07-2','kitchen-07-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-07-3','kitchen-07-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-08','Wrap It Up','kitchen-08@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-08','Rolls, Wraps, Street Food','rolls',4.3,12);
insert into restaurant_addresses values('kitchen-08','Ulsoor, Bengaluru',12.97686,77.60063);
insert into menu_categories values('kitchen-08-m','kitchen-08','Bestsellers'),('kitchen-08-s','kitchen-08','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-08-0','kitchen-08-m','Chicken Kathi Roll','Grilled chicken, sliced onion and mint sauce in a flaky wrap.',179,'rolls',false),
('kitchen-08-1','kitchen-08-m','Paneer Tikka Roll','Smoked paneer, capsicum and coriander chutney.',159,'rolls',true),
('kitchen-08-2','kitchen-08-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-08-3','kitchen-08-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-09','California Burrito','kitchen-09@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-09','Salads, Mexican, Healthy','salad',4.5,18);
insert into restaurant_addresses values('kitchen-09','Ashok Nagar, Bengaluru',12.97951,77.59344);
insert into menu_categories values('kitchen-09-m','kitchen-09','Bestsellers'),('kitchen-09-s','kitchen-09','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-09-0','kitchen-09-m','Garden Salad Bowl','Crisp greens, avocado, tomatoes and lemon dressing.',249,'salad',true),
('kitchen-09-1','kitchen-09-m','Chicken Power Bowl','Grilled chicken, crunchy lettuce and herb vinaigrette.',279,'salad',false),
('kitchen-09-2','kitchen-09-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-09-3','kitchen-09-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-10','Momo Street','kitchen-10@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-10','Tibetan, Chinese, Momos','momos',4.2,15);
insert into restaurant_addresses values('kitchen-10','Domlur, Bengaluru',12.97490,77.58731);
insert into menu_categories values('kitchen-10-m','kitchen-10','Bestsellers'),('kitchen-10-s','kitchen-10','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-10-0','kitchen-10-m','Steamed Momos','Handmade dumplings filled with cabbage, carrot and ginger.',159,'momos',true),
('kitchen-10-1','kitchen-10-m','Chicken Momos','Juicy chicken dumplings with a hot red chutney.',199,'momos',false),
('kitchen-10-2','kitchen-10-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-10-3','kitchen-10-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
insert into users(id,name,email,password_hash,role) values('kitchen-11','Third Wave Coffee','kitchen-11@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-11','Coffee, Beverages, Desserts','coffee',4.6,13);
insert into restaurant_addresses values('kitchen-11','Brigade Road, Bengaluru',12.96725,77.58789);
insert into menu_categories values('kitchen-11-m','kitchen-11','Bestsellers'),('kitchen-11-s','kitchen-11','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-11-0','kitchen-11-m','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true),
('kitchen-11-1','kitchen-11-m','Cappuccino','House espresso with a thick layer of milk foam.',159,'coffee',true),
('kitchen-11-2','kitchen-11-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-11-3','kitchen-11-s','Garden Salad Bowl','Crisp greens, avocado, tomatoes and lemon dressing.',249,'salad',true);
insert into users(id,name,email,password_hash,role) values('kitchen-12','Pasta Street','kitchen-12@demo.invalid','!','RESTAURANT');
insert into restaurants(id,cuisine,image,rating,prep_minutes) values('kitchen-12','Italian, Pasta, Pizza','pasta',4.5,20);
insert into restaurant_addresses values('kitchen-12','Cunningham Road, Bengaluru',12.96360,77.59464);
insert into menu_categories values('kitchen-12-m','kitchen-12','Bestsellers'),('kitchen-12-s','kitchen-12','Sides & extras');
insert into menu_items(id,category_id,name,description,price,image,veg) values
('kitchen-12-0','kitchen-12-m','Tomato Basil Pasta','Italian pasta tossed in tomato sauce with seasonal herbs.',299,'pasta',true),
('kitchen-12-1','kitchen-12-m','Arrabbiata Pasta','Slow-cooked tomato sugo with garlic and chilli flakes.',289,'pasta',true),
('kitchen-12-2','kitchen-12-s','Fudge Brownie','A rich chocolate square with a gooey centre.',139,'cake',true),
('kitchen-12-3','kitchen-12-s','Caffè Latte','Double espresso and silky steamed milk.',179,'coffee',true);
